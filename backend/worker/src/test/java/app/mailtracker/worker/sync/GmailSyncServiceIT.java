package app.mailtracker.worker.sync;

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
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest(properties = {
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "mailtracker.sync.enabled=false",
        // The API owns migrations in real runs; the test database needs the schema too.
        "spring.flyway.enabled=true"
})
@Testcontainers(disabledWithoutDocker = true)
class GmailSyncServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final String TOKEN_URI = "https://oauth2.googleapis.com/token";
    static final String GMAIL = "https://gmail.googleapis.com/gmail/v1/users/me";
    /** "newer_than:30d -in:chats -in:drafts", as sent on the wire. */
    static final String RECENT_LIST = GMAIL + "/messages?q=newer_than%3A30d%20-in%3Achats%20-in%3Adrafts&maxResults=100";
    static final Instant NOW = Instant.parse("2026-12-25T09:00:00Z");

    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired TokenCipher cipher;
    @Autowired WorkerProperties props;

    MockRestServiceServer google;
    GmailSyncService service;
    MailAccount account;

    @BeforeEach
    void setUp() {
        emails.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        User user = users.save(new User("sub-1", "student@example.com", "Student"));
        account = new MailAccount(user.getId(), "student@example.com");
        account.updateRefreshToken(cipher.encrypt("refresh-1"));
        account = accounts.save(account);

        RestClient.Builder builder = RestClient.builder();
        google = MockRestServiceServer.bindTo(builder).build();
        service = new GmailSyncService(new GoogleTokenClient(builder, props), new GmailClient(builder, props),
                cipher, accounts, emails, props, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void firstSyncStoresRecentReceivedMailAndRemembersHistoryPoint() {
        expectAccessToken();
        google.expect(requestTo(GMAIL + "/profile"))
                .andExpect(header("Authorization", "Bearer access-1"))
                .andRespond(json("{\"emailAddress\":\"student@example.com\",\"historyId\":\"100\"}"));
        google.expect(requestTo(RECENT_LIST))
                .andRespond(json("{\"messages\":[{\"id\":\"m1\",\"threadId\":\"t1\"},{\"id\":\"m2\",\"threadId\":\"t2\"}]}"));
        google.expect(requestTo(GMAIL + "/messages/m1?format=metadata&metadataHeaders=From&metadataHeaders=Subject"))
                .andRespond(json(message("m1", "INBOX", "\\\"Acme Careers\\\" <careers@acme.com>",
                        "Your application to Acme", "We&#39;ve received your application")));
        google.expect(requestTo(GMAIL + "/messages/m2?format=metadata&metadataHeaders=From&metadataHeaders=Subject"))
                .andRespond(json(message("m2", "SPAM", "spam@bad.example", "Win now", "spam")));

        GmailSyncService.Result result = service.sync(account);

        google.verify();
        assertThat(result).isEqualTo(new GmailSyncService.Result(GmailSyncService.Outcome.SYNCED, 1));
        List<Email> stored = emails.findByAccountIdOrderByReceivedAtDesc(account.getId(), Pageable.unpaged());
        assertThat(stored).singleElement().satisfies(e -> {
            assertThat(e.getGmailMessageId()).isEqualTo("m1");
            assertThat(e.getGmailThreadId()).isEqualTo("t-m1");
            assertThat(e.getFromEmail()).isEqualTo("careers@acme.com");
            assertThat(e.getFromName()).isEqualTo("Acme Careers");
            assertThat(e.getSubject()).isEqualTo("Your application to Acme");
            assertThat(e.getSnippet()).isEqualTo("We've received your application");
            assertThat(e.getReceivedAt()).isEqualTo(Instant.ofEpochMilli(1766600000000L));
        });
        MailAccount after = accounts.findById(account.getId()).orElseThrow();
        assertThat(after.getHistoryId()).isEqualTo(100L);
        assertThat(after.getLastSyncedAt()).isEqualTo(NOW);
    }

    @Test
    void laterSyncFetchesOnlyMessagesAddedSinceLastTime() {
        accounts.recordSync(account.getId(), 100L, NOW.minusSeconds(300));
        account = accounts.findById(account.getId()).orElseThrow();
        emails.save(new Email(account.getId(), "m1", "t1", "a@b.com", null, "old", "old", NOW.minusSeconds(3600)));

        expectAccessToken();
        google.expect(requestTo(GMAIL + "/history?startHistoryId=100&historyTypes=messageAdded"))
                .andRespond(json("{\"history\":[{\"messagesAdded\":[{\"message\":{\"id\":\"m3\"}},"
                        + "{\"message\":{\"id\":\"m1\"}}]},{\"id\":\"110\"}],\"historyId\":\"120\"}"));
        // m1 is already stored, so only m3 is downloaded.
        google.expect(requestTo(GMAIL + "/messages/m3?format=metadata&metadataHeaders=From&metadataHeaders=Subject"))
                .andRespond(json(message("m3", "INBOX", "hr@globex.com", "Interview invitation", "Hi")));

        GmailSyncService.Result result = service.sync(account);

        google.verify();
        assertThat(result.saved()).isEqualTo(1);
        assertThat(emails.countByAccountId(account.getId())).isEqualTo(2);
        assertThat(accounts.findById(account.getId()).orElseThrow().getHistoryId()).isEqualTo(120L);
    }

    @Test
    void aMessageDeletedBeforeItIsFetchedIsSkippedAndSyncMovesOn() {
        // Saving a draft replaces its message, so a "message added" can be gone a moment later.
        accounts.recordSync(account.getId(), 100L, NOW.minusSeconds(300));
        account = accounts.findById(account.getId()).orElseThrow();

        expectAccessToken();
        google.expect(requestTo(GMAIL + "/history?startHistoryId=100&historyTypes=messageAdded"))
                .andRespond(json("{\"history\":[{\"messagesAdded\":[{\"message\":{\"id\":\"gone\"}},"
                        + "{\"message\":{\"id\":\"m3\"}}]}],\"historyId\":\"130\"}"));
        google.expect(requestTo(GMAIL + "/messages/gone?format=metadata&metadataHeaders=From&metadataHeaders=Subject"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        google.expect(requestTo(GMAIL + "/messages/m3?format=metadata&metadataHeaders=From&metadataHeaders=Subject"))
                .andRespond(json(message("m3", "INBOX", "hr@globex.com", "Interview invitation", "Hi")));

        GmailSyncService.Result result = service.sync(account);

        google.verify();
        assertThat(result.outcome()).isEqualTo(GmailSyncService.Outcome.SYNCED);
        assertThat(result.saved()).isEqualTo(1);
        // The history point moves past the deleted message, so it is never asked for again.
        assertThat(accounts.findById(account.getId()).orElseThrow().getHistoryId()).isEqualTo(130L);
    }

    @Test
    void expiredHistoryFallsBackToReadingRecentMail() {
        accounts.recordSync(account.getId(), 5L, NOW.minusSeconds(86400 * 10));
        account = accounts.findById(account.getId()).orElseThrow();

        expectAccessToken();
        google.expect(requestTo(GMAIL + "/history?startHistoryId=5&historyTypes=messageAdded"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        google.expect(requestTo(GMAIL + "/profile"))
                .andRespond(json("{\"historyId\":\"900\"}"));
        google.expect(requestTo(RECENT_LIST))
                .andRespond(json("{\"resultSizeEstimate\":0}"));

        assertThat(service.sync(account).outcome()).isEqualTo(GmailSyncService.Outcome.SYNCED);
        google.verify();
        assertThat(accounts.findById(account.getId()).orElseThrow().getHistoryId()).isEqualTo(900L);
    }

    @Test
    void revokedTokenMarksAccountForReconnect() {
        google.expect(requestTo(TOKEN_URI))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"invalid_grant\",\"error_description\":\"Token has been expired or revoked.\"}"));

        GmailSyncService.Result result = service.sync(account);

        assertThat(result.outcome()).isEqualTo(GmailSyncService.Outcome.NEEDS_REAUTH);
        assertThat(accounts.findById(account.getId()).orElseThrow().getStatus())
                .isEqualTo(MailAccount.Status.NEEDS_REAUTH);
    }

    @Test
    void revokedTokenDoesNotOverrideANewerSignIn() {
        String oldToken = account.getRefreshTokenEnc();
        MailAccount fresh = accounts.findById(account.getId()).orElseThrow();
        fresh.updateRefreshToken(cipher.encrypt("refresh-2"));
        accounts.save(fresh);

        int changed = accounts.markNeedsReauth(account.getId(), oldToken, NOW);

        assertThat(changed).isZero();
        assertThat(accounts.findById(account.getId()).orElseThrow().getStatus())
                .isEqualTo(MailAccount.Status.CONNECTED);
    }

    private void expectAccessToken() {
        google.expect(requestTo(TOKEN_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(java.util.Map.of(
                        "refresh_token", "refresh-1", "grant_type", "refresh_token", "client_id", "test-client")))
                .andRespond(json("{\"access_token\":\"access-1\",\"expires_in\":3599}"));
    }

    private static String message(String id, String label, String from, String subject, String snippet) {
        return "{\"id\":\"" + id + "\",\"threadId\":\"t-" + id + "\",\"labelIds\":[\"" + label + "\"],"
                + "\"snippet\":\"" + snippet + "\",\"internalDate\":\"1766600000000\","
                + "\"payload\":{\"headers\":[{\"name\":\"From\",\"value\":\"" + from + "\"},"
                + "{\"name\":\"Subject\",\"value\":\"" + subject + "\"}]}}";
    }

    private static org.springframework.test.web.client.ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }

}
