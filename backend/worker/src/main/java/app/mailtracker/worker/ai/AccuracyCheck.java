package app.mailtracker.worker.ai;

import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.ai.AccuracyLabels.Label;
import app.mailtracker.worker.ai.AccuracyReport.How;
import app.mailtracker.worker.ai.AccuracyReport.Outcome;
import app.mailtracker.worker.config.WorkerProperties;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import app.mailtracker.worker.sync.Sender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Measures how well emails are sorted, using the hand-labelled emails in ai-testset. Each email
 * is fetched from Gmail and sorted exactly as the worker sorts it (fixed rules first, then the
 * AI), then compared with its label. Nothing is saved to the database.
 *
 * <p>Started with {@code EVAL_LABELS=path/to/labels.csv} (see ai-testset/README.md); the
 * worker then runs this once and exits instead of syncing.
 */
@Component
@ConditionalOnExpression("'${mailtracker.eval.labels:}' != ''")
class AccuracyCheck implements ApplicationRunner {

    private final MailAccountRepository accounts;
    private final UserRepository users;
    private final GoogleTokenClient tokens;
    private final GmailClient gmail;
    private final TokenCipher cipher;
    private final EmailClassifier classifier;
    private final WorkerProperties.Ai settings;
    private final ConfigurableApplicationContext context;
    private final Path labelsFile;
    private final String accountAddress;
    private final PrintStream out = System.out;

    AccuracyCheck(MailAccountRepository accounts, UserRepository users, GoogleTokenClient tokens, GmailClient gmail, TokenCipher cipher,
                  EmailClassifier classifier, WorkerProperties props, ConfigurableApplicationContext context,
                  @Value("${mailtracker.eval.labels}") String labelsFile,
                  @Value("${mailtracker.eval.account:}") String accountAddress) {
        this.accounts = accounts;
        this.users = users;
        this.tokens = tokens;
        this.gmail = gmail;
        this.cipher = cipher;
        this.classifier = classifier;
        this.settings = props.ai();
        this.context = context;
        this.labelsFile = Path.of(labelsFile);
        this.accountAddress = accountAddress;
    }

    @Override
    public void run(ApplicationArguments args) {
        int exitCode;
        try {
            exitCode = check();
        } catch (IllegalArgumentException | IllegalStateException | IOException e) {
            out.println("Accuracy check stopped: " + e.getMessage());
            exitCode = 1;
        }
        int code = exitCode;
        System.exit(SpringApplication.exit(context, () -> code));
    }

    int check() throws IOException {
        if (!classifier.enabled()) {
            throw new IllegalStateException("AI sorting is off. Set ANTHROPIC_API_KEY (and AI_ENABLED=true).");
        }
        if (!Files.isRegularFile(labelsFile)) {
            throw new IllegalArgumentException("No labels file at " + labelsFile.toAbsolutePath());
        }
        List<Label> labels = AccuracyLabels.read(labelsFile);
        if (labels.isEmpty()) {
            throw new IllegalArgumentException("No labelled emails in " + labelsFile.toAbsolutePath());
        }
        MailAccount account = account();
        ZoneId zone = userZone(account);
        String accessToken = tokens.accessToken(cipher.decrypt(account.getRefreshTokenEnc()));
        out.printf("Sorting %d labelled emails with %s...%n", labels.size(), settings.model());

        List<Outcome> outcomes = new ArrayList<>();
        for (Label label : labels) {
            outcomes.add(sort(accessToken, label, zone));
            if (outcomes.size() % 10 == 0) {
                out.printf("  %d/%d%n", outcomes.size(), labels.size());
            }
        }

        AccuracyReport report = new AccuracyReport(outcomes);
        Path details = labelsFile.toAbsolutePath().resolveSibling("accuracy-results.csv");
        Files.writeString(details, report.csv(), StandardCharsets.UTF_8);
        out.print(report.text(settings.model()));
        out.printf("%nEvery email side by side: %s%n", details);
        return 0;
    }

    /** The one connected account, or the one named by EVAL_ACCOUNT when there are several. */
    private MailAccount account() {
        List<MailAccount> connected = accounts.findByStatusAndRefreshTokenEncIsNotNull(MailAccount.Status.CONNECTED);
        if (!accountAddress.isBlank()) {
            return connected.stream().filter(a -> accountAddress.equalsIgnoreCase(a.getEmailAddress())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No connected Gmail account " + accountAddress));
        }
        if (connected.size() == 1) return connected.getFirst();
        throw new IllegalStateException(connected.isEmpty()
                ? "No connected Gmail account. Sign in to the app with the Gmail the labels came from."
                : "Several Gmail accounts are connected: set EVAL_ACCOUNT to the one the labels came from.");
    }

    /** Sorts one email the way ClassificationService does, without saving it. */
    Outcome sort(String accessToken, Label label, ZoneId zone) {
        GmailClient.Message message;
        try {
            message = gmail.fullMessage(accessToken, label.gmailMessageId());
        } catch (HttpClientErrorException.NotFound e) {
            return new Outcome(label, How.GONE, null, "not in Gmail", null);
        }
        String subject = message.header("Subject");
        Sender from = Sender.parse(message.header("From"));

        Optional<Classification> byRule = FixedRules.match(from.email(), subject);
        if (byRule.isPresent()) {
            Classification result = byRule.get();
            if (result.category() == Classification.Category.BOUNCE) {
                result = Bounces.withBouncedCompany(result, message);
            }
            return new Outcome(label, How.RULE, result, null, subject);
        }

        Instant received = message.internalDate() == null ? Instant.now()
                : Instant.ofEpochMilli(Long.parseLong(message.internalDate()));
        EmailInput input = new EmailInput(from.email(), from.name(), subject, received.atZone(zone),
                EmailText.clean(message.payload(), settings.maxInputChars()));
        return switch (classifier.classify(input)) {
            case EmailClassifier.Sorted sorted -> new Outcome(label, How.AI, sorted.classification(), null, subject);
            case EmailClassifier.Unsorted unsorted -> new Outcome(label, How.UNSORTED, null, unsorted.reason(), subject);
        };
    }

    /** The account owner's timezone, as the worker uses when sorting, so dates read the same. */
    private ZoneId userZone(MailAccount account) {
        return users.findById(account.getUserId())
                .map(user -> {
                    try {
                        return ZoneId.of(user.getTimezone());
                    } catch (DateTimeException e) {
                        return (ZoneId) ZoneOffset.UTC;
                    }
                })
                .orElse(ZoneOffset.UTC);
    }
}
