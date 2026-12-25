package app.mailtracker.worker.ai;

import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.config.WorkerProperties;
import app.mailtracker.worker.gmail.GmailAccessRevokedException;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Sorts stored emails that have not been sorted yet, cheapest layer first: fixed rules, then
 * one AI call per email. The email text is downloaded only for the AI call and never stored.
 *
 * <p>If the AI fails in a way worth retrying (network, rate limit, outage), the email stays
 * unsorted and the rest of this account's batch waits for the next run. If the AI declines or
 * answers badly, the email is marked as looked at, with priority 3 and no category, so a person
 * still sees it and it is never archived automatically.
 */
@Service
public class ClassificationService {

    private static final Logger log = LoggerFactory.getLogger(ClassificationService.class);

    static final int UNSORTED_PRIORITY = 3;

    private final EmailRepository emails;
    private final UserRepository users;
    private final EmailClassifier classifier;
    private final GoogleTokenClient tokens;
    private final GmailClient gmail;
    private final TokenCipher cipher;
    private final WorkerProperties.Ai settings;
    private final Clock clock;

    public ClassificationService(EmailRepository emails, UserRepository users, EmailClassifier classifier,
                                 GoogleTokenClient tokens, GmailClient gmail, TokenCipher cipher,
                                 WorkerProperties props, Clock clock) {
        this.emails = emails;
        this.users = users;
        this.classifier = classifier;
        this.tokens = tokens;
        this.gmail = gmail;
        this.cipher = cipher;
        this.settings = props.ai();
        this.clock = clock;
    }

    /** @return how many emails were sorted (or marked as unsortable) in this run. */
    public int sortPending(MailAccount account) {
        List<Email> pending = emails.findByAccountIdAndProcessedAtIsNullOrderByReceivedAtDesc(
                account.getId(), PageRequest.of(0, settings.batchSize()));
        if (pending.isEmpty()) {
            return 0;
        }
        ZoneId zone = userZone(account);
        String accessToken = null;
        int done = 0;
        for (Email email : pending) {
            Optional<Classification> byRule = FixedRules.match(email.getFromEmail(), email.getSubject());
            if (byRule.isPresent()) {
                Classification result = byRule.get();
                if (result.category() == Classification.Category.BOUNCE) {
                    try {
                        if (accessToken == null) {
                            accessToken = tokens.accessToken(cipher.decrypt(account.getRefreshTokenEnc()));
                        }
                        result = Bounces.withBouncedCompany(result,
                                gmail.fullMessage(accessToken, email.getGmailMessageId()));
                    } catch (RuntimeException e) {
                        // The bounce is still shown in the inbox; it just is not put on a card.
                        log.info("Could not read bounce details for email {}: {}", email.getId(),
                                e.getClass().getSimpleName());
                    }
                }
                save(email, result);
                done++;
                continue;
            }
            if (!classifier.enabled()) {
                continue; // waits until an API key is configured
            }
            try {
                if (accessToken == null) {
                    accessToken = tokens.accessToken(cipher.decrypt(account.getRefreshTokenEnc()));
                }
                GmailClient.Message message = gmail.fullMessage(accessToken, email.getGmailMessageId());
                EmailInput input = new EmailInput(email.getFromEmail(), email.getFromName(), email.getSubject(),
                        email.getReceivedAt().atZone(zone), EmailText.clean(message.payload(), settings.maxInputChars()));
                switch (classifier.classify(input)) {
                    case EmailClassifier.Sorted sorted -> save(email, sorted.classification());
                    case EmailClassifier.Unsorted unsorted -> saveUnsorted(email, unsorted.reason());
                }
                done++;
            } catch (HttpClientErrorException.NotFound e) {
                // Deleted in Gmail since the sync: nothing left to read.
                saveUnsorted(email, "gone_from_gmail");
                done++;
            } catch (GmailAccessRevokedException e) {
                log.warn("Sorting stopped for account {}: Gmail access lost", account.getId());
                break;
            } catch (RuntimeException e) {
                log.warn("AI sorting paused for account {}, will retry next run: {}: {}", account.getId(),
                        e.getClass().getSimpleName(), e.getMessage());
                break;
            }
        }
        return done;
    }

    private void save(Email email, Classification c) {
        email.applySorting(c.category().name(), c.priority(), c.priorityReason(), c.needsAction(), c.summary(),
                ClassificationParser.toJson(c), Instant.now(clock));
        emails.save(email);
    }

    private void saveUnsorted(Email email, String reason) {
        log.info("Email {} left unsorted: {}", email.getId(), reason);
        email.applySorting(null, UNSORTED_PRIORITY, "Could not be sorted automatically", false, null,
                ClassificationParser.unsortedJson(reason), Instant.now(clock));
        emails.save(email);
    }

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
