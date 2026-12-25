package app.mailtracker.worker.ai;

import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.config.WorkerProperties;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest(properties = {
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "mailtracker.sync.enabled=false",
        "spring.flyway.enabled=true"
})
@Testcontainers(disabledWithoutDocker = true)
class ClassificationServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final String TOKEN_URI = "https://oauth2.googleapis.com/token";
    static final String GMAIL = "https://gmail.googleapis.com/gmail/v1/users/me";
    static final Instant NOW = Instant.parse("2026-12-25T09:00:00Z");

    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired TokenCipher cipher;
    @Autowired WorkerProperties props;

    MockRestServiceServer google;
    RestClient.Builder builder;
    MailAccount account;
    final List<EmailInput> seenByAi = new ArrayList<>();

    @BeforeEach
    void setUp() {
        emails.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        User user = users.save(new User("sub-1", "student@example.com", "Student"));
        account = new MailAccount(user.getId(), "student@example.com");
        account.updateRefreshToken(cipher.encrypt("refresh-1"));
        account = accounts.save(account);
        builder = RestClient.builder();
        google = MockRestServiceServer.bindTo(builder).build();
        seenByAi.clear();
    }

    ClassificationService service(Function<EmailInput, EmailClassifier.Result> ai) {
        EmailClassifier classifier = new EmailClassifier() {
            @Override public boolean enabled() { return true; }
            @Override public Result classify(EmailInput email) {
                seenByAi.add(email);
                return ai.apply(email);
            }
        };
        return service(classifier);
    }

    ClassificationService service(EmailClassifier classifier) {
        return new ClassificationService(emails, users, classifier, new GoogleTokenClient(builder, props),
                new GmailClient(builder, props), cipher, props, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    Email stored(String id, String from, String subject) {
        return emails.save(new Email(account.getId(), id, "t-" + id, from, null, subject, "snippet",
                NOW.minusSeconds(3600)));
    }

    void expectTokenAndBody(String id, String text) {
        google.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"access-1\"}", MediaType.APPLICATION_JSON));
        expectBody(id, text);
    }

    void expectBody(String id, String text) {
        String data = Base64.getUrlEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
        google.expect(requestTo(GMAIL + "/messages/" + id + "?format=full"))
                .andRespond(withSuccess("{\"id\":\"" + id + "\",\"payload\":{\"mimeType\":\"text/plain\","
                        + "\"body\":{\"data\":\"" + data + "\"}}}", MediaType.APPLICATION_JSON));
    }

    Email reload(Email e) {
        return emails.findById(e.getId()).orElseThrow();
    }

    @Test
    void fixedRulesSortWithoutTheAiOrGmail() {
        Email alert = stored("j1", "jobalerts-noreply@linkedin.com", "10 new jobs for you");
        google.expect(never(), requestTo(TOKEN_URI));

        int done = service(e -> { throw new AssertionError("AI must not be called"); }).sortPending(account);

        google.verify();
        assertThat(done).isEqualTo(1);
        Email after = reload(alert);
        assertThat(after.getCategory()).isEqualTo("JOB_ALERT");
        assertThat(after.getPriority()).isEqualTo((short) 1);
        assertThat(after.getProcessedAt()).isEqualTo(NOW);
        assertThat(after.getAiJson()).contains("\"source\": \"RULE\"");
    }

    @Test
    void aBounceIsSortedByRuleAndNamesTheCompanyThatCouldNotBeReached() {
        Email bounce = stored("b1", "mailer-daemon@googlemail.com", "Delivery Status Notification (Failure)");
        google.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"access-1\"}", MediaType.APPLICATION_JSON));
        google.expect(requestTo(GMAIL + "/messages/b1?format=full"))
                .andRespond(withSuccess("{\"id\":\"b1\",\"payload\":{\"mimeType\":\"multipart/report\",\"headers\":["
                        + "{\"name\":\"X-Failed-Recipients\",\"value\":\"hr@careers.3cs.lk\"}]}}", MediaType.APPLICATION_JSON));

        service(e -> { throw new AssertionError("AI must not be called"); }).sortPending(account);

        google.verify();
        Email after = reload(bounce);
        assertThat(after.getCategory()).isEqualTo("BOUNCE");
        assertThat(after.getPriority()).isEqualTo((short) 5);
        assertThat(after.getAiJson()).contains("\"company\": \"3cs.lk\"", "\"stage\": \"NOT_DELIVERED\"",
                "\"company_domain\": \"3cs.lk\"");
    }

    @Test
    void aiSortsTheRestUsingTheCleanedBodyInTheUsersTimeZone() throws Exception {
        Email email = stored("m1", "careers@acme.com", "Your application");
        expectTokenAndBody("m1", "Thanks for applying to Acme.\n> quoted old mail");
        Classification answer = ClassificationParser.parse(ClassificationParserTest.PLAN_EXAMPLE);

        service(e -> new EmailClassifier.Sorted(answer)).sortPending(account);

        google.verify();
        assertThat(seenByAi).singleElement().satisfies(input -> {
            assertThat(input.text()).isEqualTo("Thanks for applying to Acme.");
            assertThat(input.receivedAt().getZone().getId()).isEqualTo("Asia/Colombo");
        });
        Email after = reload(email);
        assertThat(after.getCategory()).isEqualTo("APPLICATION");
        assertThat(after.getPriority()).isEqualTo((short) 4);
        assertThat(after.getPriorityReason()).isEqualTo("Company replied about your application");
        assertThat(after.isNeedsAction()).isTrue();
        assertThat(after.getSummary()).startsWith("Ultra Aluminium confirmed");
        assertThat(after.getAiJson()).contains("\"company\": \"Ultra Aluminium\"");
    }

    @Test
    void aRefusalLeavesTheEmailVisibleAtPriorityThreeAndDoesNotRetry() {
        Email email = stored("m1", "someone@example.com", "Hello");
        expectTokenAndBody("m1", "text");

        service(e -> new EmailClassifier.Unsorted("refusal:cyber")).sortPending(account);

        Email after = reload(email);
        assertThat(after.getCategory()).isNull();
        assertThat(after.getPriority()).isEqualTo((short) 3);
        assertThat(after.getProcessedAt()).isEqualTo(NOW);
        assertThat(after.getAiJson()).contains("refusal:cyber");
        assertThat(emails.findByAccountIdAndProcessedAtIsNullOrderByReceivedAtDesc(
                account.getId(), org.springframework.data.domain.Pageable.unpaged())).isEmpty();
    }

    @Test
    void anAiOutageKeepsEmailsWaitingForTheNextRun() {
        // Newest first: m1 arrived after m2, so it is tried first.
        Email first = emails.save(new Email(account.getId(), "m1", "t1", "a@example.com", null, "One", "s",
                NOW.minusSeconds(60)));
        Email second = stored("m2", "b@example.com", "Two");
        expectTokenAndBody("m1", "text");

        int done = service(e -> { throw new IllegalStateException("API down"); }).sortPending(account);

        assertThat(done).isZero();
        assertThat(seenByAi).hasSize(1); // stopped after the first failure instead of hammering the API
        assertThat(reload(first).getProcessedAt()).isNull();
        assertThat(reload(second).getProcessedAt()).isNull();
        google.verify(); // m2 was never downloaded
    }

    @Test
    void withoutAnApiKeyOnlyTheFixedRulesRun() {
        Email code = stored("c1", "no-reply@bank.example", "482913 is your code");
        Email normal = stored("m1", "hr@acme.com", "Interview invitation");
        google.expect(never(), requestTo(TOKEN_URI));

        int done = service(EmailClassifier.DISABLED).sortPending(account);

        assertThat(done).isEqualTo(1);
        assertThat(reload(code).getCategory()).isEqualTo("CODE_SECURITY");
        assertThat(reload(normal).getProcessedAt()).isNull();
    }

    @Test
    void anEmailDeletedFromGmailIsMarkedAndSkipped() {
        Email email = stored("gone", "x@example.com", "Deleted later");
        google.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"access-1\"}", MediaType.APPLICATION_JSON));
        google.expect(requestTo(GMAIL + "/messages/gone?format=full")).andRespond(withStatus(HttpStatus.NOT_FOUND));

        service(e -> { throw new AssertionError("AI must not be called"); }).sortPending(account);

        assertThat(reload(email).getAiJson()).contains("gone_from_gmail");
    }
}
