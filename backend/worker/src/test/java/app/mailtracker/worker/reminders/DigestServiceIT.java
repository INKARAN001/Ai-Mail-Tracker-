package app.mailtracker.worker.reminders;

import app.mailtracker.common.attention.Attention;
import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.Reminder;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.TrackedProcess;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.ReminderRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.config.WorkerProperties;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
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
class DigestServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final String TOKEN_URI = "https://oauth2.googleapis.com/token";
    static final String INSERT_URI = "https://gmail.googleapis.com/gmail/v1/users/me/messages?internalDateSource=dateHeader";
    /** 07:30 in Colombo (UTC+5:30), the default digest time and timezone. */
    static final Instant DIGEST_TIME = Instant.parse("2026-12-25T02:00:00Z");

    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired TrackedProcessRepository cards;
    @Autowired DeadlineRepository deadlines;
    @Autowired ReminderRepository reminders;
    @Autowired Attention attention;
    @Autowired TokenCipher cipher;
    @Autowired WorkerProperties props;

    MockRestServiceServer google;
    RestClient.Builder builder;
    User user;
    MailAccount account;

    @BeforeEach
    void setUp() {
        reminders.deleteAll();
        deadlines.deleteAll();
        cards.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        user = users.save(new User("sub-1", "student@example.com", "Student"));
        MailAccount a = new MailAccount(user.getId(), "student@example.com");
        a.updateRefreshToken(cipher.encrypt("refresh-1"));
        account = accounts.save(a);
        builder = RestClient.builder();
        google = MockRestServiceServer.bindTo(builder).build();
    }

    DigestService at(Instant now) {
        return new DigestService(users, reminders, attention, new GoogleTokenClient(builder, props),
                new GmailClient(builder, props), cipher, Clock.fixed(now, ZoneOffset.UTC), "https://tracker.example");
    }

    void somethingNeedsAttention() {
        TrackedProcess silent = new TrackedProcess(user.getId(), "Acme Software", null, "Intern", Stage.APPLIED,
                "DIRECT", DIGEST_TIME.minus(Duration.ofDays(20)));
        cards.save(silent);
        TrackedProcess tested = cards.save(new TrackedProcess(user.getId(), "Globex", null, null, Stage.ASSESSMENT,
                "DIRECT", DIGEST_TIME.minus(Duration.ofDays(1))));
        deadlines.save(new Deadline(user.getId(), null, tested.getId(), "Online test",
                DIGEST_TIME.plus(Duration.ofHours(30)), Deadline.Kind.TEST));
    }

    /** Expects one digest to be put in the inbox; returns its decoded text once the call happened. */
    AtomicReference<String> expectDigest() {
        AtomicReference<String> message = new AtomicReference<>();
        google.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"access-1\"}", MediaType.APPLICATION_JSON));
        google.expect(requestTo(INSERT_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    String json = ((MockClientHttpRequest) request).getBodyAsString();
                    assertThat(json).contains("\"INBOX\"", "\"UNREAD\"");
                    Matcher raw = Pattern.compile("\"raw\":\"([^\"]+)\"").matcher(json);
                    assertThat(raw.find()).isTrue();
                    message.set(new String(Base64.getUrlDecoder().decode(raw.group(1)), StandardCharsets.UTF_8));
                })
                .andRespond(withSuccess("{\"id\":\"digest-1\"}", MediaType.APPLICATION_JSON));
        return message;
    }

    static String bodyOf(String rfc822) {
        String base64 = rfc822.substring(rfc822.indexOf("\r\n\r\n") + 4).replaceAll("\\s", "");
        return new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
    }

    @Test
    void theDigestGoesIntoTheInboxOnceADayAtTheUsersTime() {
        somethingNeedsAttention();
        AtomicReference<String> message = expectDigest();

        assertThat(at(DIGEST_TIME.minusSeconds(60)).sendIfDue(account)).isEqualTo(DigestService.Outcome.NOT_YET);
        assertThat(at(DIGEST_TIME.plusSeconds(300)).sendIfDue(account)).isEqualTo(DigestService.Outcome.SENT);
        assertThat(at(DIGEST_TIME.plusSeconds(1200)).sendIfDue(account)).isEqualTo(DigestService.Outcome.ALREADY_DONE);
        google.verify();

        String rfc822 = message.get();
        assertThat(rfc822).contains("From: Ai Mail Tracker <digest@mailtracker.invalid>", "To: <student@example.com>",
                "Content-Type: text/plain; charset=UTF-8");
        String body = bodyOf(rfc822);
        assertThat(body)
                .contains("DEADLINES", "- Online test (Globex): Sat 26 Dec, 13:30")
                .contains("NO REPLY FOR 14 DAYS", "No news from Acme Software for 20 days (Intern)")
                .contains("https://tracker.example", "once a day at 07:30")
                .doesNotContain("NOT DELIVERED");
        assertThat(reminders.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getChannel()).isEqualTo(Reminder.Channel.GMAIL));
    }

    @Test
    void nothingIsSentOnADayWhenNothingNeedsAttention() {
        assertThat(at(DIGEST_TIME.plusSeconds(60)).sendIfDue(account)).isEqualTo(DigestService.Outcome.NOTHING_TO_SEND);
        assertThat(at(DIGEST_TIME.plusSeconds(600)).sendIfDue(account)).isEqualTo(DigestService.Outcome.ALREADY_DONE);
        google.verify(); // no calls to Google at all
    }

    @Test
    void aTurnedOffDigestIsNeverSent() {
        somethingNeedsAttention();
        user.setDigestEnabled(false);
        users.save(user);

        assertThat(at(DIGEST_TIME.plusSeconds(60)).sendIfDue(account)).isEqualTo(DigestService.Outcome.OFF);
        google.verify();
    }

    @Test
    void aDigestMoreThan12HoursLateIsSkipped() {
        somethingNeedsAttention();

        assertThat(at(DIGEST_TIME.plus(Duration.ofHours(13))).sendIfDue(account))
                .isEqualTo(DigestService.Outcome.TOO_LATE);
        google.verify();
    }

    @Test
    void aFailedSendIsTriedAgainOnTheNextRun() {
        somethingNeedsAttention();
        google.expect(requestTo(TOKEN_URI))
                .andRespond(withSuccess("{\"access_token\":\"access-1\"}", MediaType.APPLICATION_JSON));
        google.expect(requestTo(INSERT_URI)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> at(DIGEST_TIME.plusSeconds(60)).sendIfDue(account)).isInstanceOf(RuntimeException.class);
        assertThat(reminders.count()).isZero();

        google.reset();
        expectDigest();
        assertThat(at(DIGEST_TIME.plusSeconds(400)).sendIfDue(account)).isEqualTo(DigestService.Outcome.SENT);
        google.verify();
    }

    @Test
    void theNextDayGetsItsOwnDigest() {
        somethingNeedsAttention();
        expectDigest();
        at(DIGEST_TIME.plusSeconds(60)).sendIfDue(account);
        google.verify();

        google.reset();
        expectDigest();
        assertThat(at(DIGEST_TIME.plus(Duration.ofDays(1)).plusSeconds(60)).sendIfDue(account))
                .isEqualTo(DigestService.Outcome.SENT);
        google.verify();
        assertThat(reminders.count()).isEqualTo(2);
    }
}
