package app.mailtracker.worker.ai;

import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.config.WorkerProperties;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccuracyCheckTest {

    @TempDir Path dir;

    final MailAccountRepository accounts = mock(MailAccountRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final GoogleTokenClient tokens = mock(GoogleTokenClient.class);
    final GmailClient gmail = mock(GmailClient.class);
    final TokenCipher cipher = mock(TokenCipher.class);
    final MailAccount account = mock(MailAccount.class);
    final List<EmailInput> sentToAi = new ArrayList<>();
    boolean aiOn = true;

    final EmailClassifier classifier = new EmailClassifier() {
        @Override
        public boolean enabled() {
            return aiOn;
        }

        @Override
        public Result classify(EmailInput email) {
            sentToAi.add(email);
            return new Sorted(new Classification(Classification.Category.APPLICATION, 3, "applied", false, false,
                    "Thanks for applying", new Classification.Application("Acme", "Intern", Stage.APPLIED, null),
                    List.of(), "AI"));
        }
    };

    @BeforeEach
    void connectedAccount() {
        UUID userId = UUID.randomUUID();
        when(account.getUserId()).thenReturn(userId);
        when(account.getEmailAddress()).thenReturn("me@gmail.com");
        when(account.getRefreshTokenEnc()).thenReturn("enc");
        when(accounts.findByStatusAndRefreshTokenEncIsNotNull(MailAccount.Status.CONNECTED))
                .thenReturn(List.of(account));
        when(users.findById(userId)).thenReturn(Optional.of(new User("sub", "me@gmail.com", "Me")));
        when(cipher.decrypt("enc")).thenReturn("refresh");
        when(tokens.accessToken("refresh")).thenReturn("access");
    }

    AccuracyCheck check(Path labels, String account) {
        WorkerProperties props = new WorkerProperties("key", null, null,
                new WorkerProperties.Ai(true, "sk", "claude-haiku-5-5", 100, 2000));
        return new AccuracyCheck(accounts, users, tokens, gmail, cipher, classifier, props,
                mock(ConfigurableApplicationContext.class), labels.toString(), account);
    }

    static GmailClient.Message message(String id, String from, String subject, String body) {
        String data = Base64.getUrlEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8));
        return new GmailClient.Message(id, "t-" + id, List.of("INBOX"), body, "1767225600000",
                new GmailClient.Payload("text/plain", List.of(new GmailClient.Header("From", from),
                        new GmailClient.Header("Subject", subject)), new GmailClient.Body(data), null));
    }

    Path labels(String rows) throws Exception {
        Path file = dir.resolve("labels.csv");
        Files.writeString(file, "gmail_message_id,category,priority,needs_action,company,stage,notes\n" + rows);
        return file;
    }

    @Test
    void sortsEachLabelledEmailLikeTheWorkerAndWritesTheDetailsNextToTheLabels() throws Exception {
        Path file = labels("""
                alert,JOB_ALERT,1,false,,,
                applied,APPLICATION,3,false,Acme (Pvt) Ltd,APPLIED,
                gone,ORDER,2,false,,,
                """);
        when(gmail.fullMessage("access", "alert"))
                .thenReturn(message("alert", "jobalerts-noreply@linkedin.com", "10 new jobs", "Jobs for you"));
        when(gmail.fullMessage("access", "applied"))
                .thenReturn(message("applied", "\"Acme Careers\" <careers@acme.lk>", "Thanks for applying",
                        "We received your application for the intern role."));
        when(gmail.fullMessage("access", "gone")).thenThrow(
                HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, null, null));

        assertThat(check(file, "").check()).isZero();

        // The job alert is caught by a fixed rule; only the other email goes to the AI.
        assertThat(sentToAi).singleElement().satisfies(input -> {
            assertThat(input.fromEmail()).isEqualTo("careers@acme.lk");
            assertThat(input.fromName()).isEqualTo("Acme Careers");
            assertThat(input.subject()).isEqualTo("Thanks for applying");
            assertThat(input.receivedAt().getZone()).isEqualTo(ZoneId.of("Asia/Colombo"));
            assertThat(input.text()).contains("intern role");
        });
        List<String> details = Files.readAllLines(dir.resolve("accuracy-results.csv"));
        assertThat(details).hasSize(4);
        assertThat(details.get(1)).startsWith("alert,rule,true,JOB_ALERT,JOB_ALERT,1,1");
        assertThat(details.get(2)).startsWith("applied,ai,true,APPLICATION,APPLICATION,3,3,false,false,"
                + "Acme (Pvt) Ltd,Acme,APPLIED,APPLIED");
        assertThat(details.get(3)).startsWith("gone,gone,,ORDER,");
    }

    @Test
    void stopsBeforeCallingAnythingWhenTheAiIsOff() throws Exception {
        aiOn = false;
        Path file = labels("m1,PERSON,4,true,,,\n");

        assertThatThrownBy(() -> check(file, "").check()).hasMessageContaining("ANTHROPIC_API_KEY");
        verifyNoInteractions(gmail, tokens);
    }

    @Test
    void saysWhereItLookedWhenTheLabelsFileIsMissing() {
        assertThatThrownBy(() -> check(dir.resolve("nope.csv"), "").check())
                .hasMessageStartingWith("No labels file at ")
                .hasMessageContaining("nope.csv");
    }

    @Test
    void withSeveralAccountsTheOneTheLabelsCameFromMustBeNamed() throws Exception {
        MailAccount other = mock(MailAccount.class);
        when(other.getEmailAddress()).thenReturn("other@gmail.com");
        when(accounts.findByStatusAndRefreshTokenEncIsNotNull(MailAccount.Status.CONNECTED))
                .thenReturn(List.of(other, account));
        when(gmail.fullMessage(any(), any())).thenReturn(message("m1", "a@b.lk", "hi", "hello"));
        Path file = labels("m1,APPLICATION,3,false,Acme,APPLIED,\n");

        assertThatThrownBy(() -> check(file, "").check()).hasMessageContaining("set EVAL_ACCOUNT");
        assertThat(check(file, "ME@gmail.com").check()).isZero();
        verify(cipher).decrypt("enc");
    }
}
