package app.mailtracker.worker.push;

import app.mailtracker.common.attention.Attention;
import app.mailtracker.common.domain.PushSubscription;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.TrackedProcess;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.PushSubscriptionRepository;
import app.mailtracker.common.repo.ReminderRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
import app.mailtracker.common.repo.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

@SpringBootTest(properties = {
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "mailtracker.sync.enabled=false",
        "spring.flyway.enabled=true"
})
@Testcontainers(disabledWithoutDocker = true)
class PushServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/browser-1";
    /** Noon in Colombo (UTC+5:30), the default timezone. */
    static final Instant NOON = Instant.parse("2026-12-25T06:30:00Z");
    static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    @Autowired UserRepository users;
    @Autowired PushSubscriptionRepository subscriptions;
    @Autowired ReminderRepository reminders;
    @Autowired TrackedProcessRepository cards;
    @Autowired DeadlineRepository deadlines;
    @Autowired Attention attention;

    MockRestServiceServer pushService;
    RestClient.Builder builder;
    User user;
    KeyPair browser;
    byte[] auth;

    @BeforeEach
    void setUp() throws Exception {
        reminders.deleteAll();
        subscriptions.deleteAll();
        deadlines.deleteAll();
        cards.deleteAll();
        users.deleteAll();
        user = users.save(new User("sub-1", "student@example.com", "Student"));
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        browser = generator.generateKeyPair();
        auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        subscriptions.save(new PushSubscription(user.getId(), ENDPOINT,
                B64.encodeToString(WebPushCrypto.encodePoint((ECPublicKey) browser.getPublic())), B64.encodeToString(auth)));
        builder = RestClient.builder();
        pushService = MockRestServiceServer.bindTo(builder).build();
    }

    PushService at(Instant now) {
        return at(now, WebPushCryptoTest.AS_PUBLIC, WebPushCryptoTest.AS_PRIVATE);
    }

    PushService at(Instant now, String publicKey, String privateKey) {
        return new PushService(users, subscriptions, reminders, attention, builder, Clock.fixed(now, ZoneOffset.UTC),
                publicKey, privateKey, "", "https://tracker.example");
    }

    void silentApplications(String... companies) {
        for (String company : companies) {
            cards.save(new TrackedProcess(user.getId(), company, null, null, Stage.APPLIED, "DIRECT",
                    NOON.minus(Duration.ofDays(20))));
        }
    }

    AtomicReference<String> expectPush(HttpStatus reply) {
        AtomicReference<String> text = new AtomicReference<>();
        pushService.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Content-Encoding", "aes128gcm"))
                .andExpect(header("TTL", "86400"))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Authorization"))
                        .startsWith("vapid t=").endsWith(", k=" + WebPushCryptoTest.AS_PUBLIC))
                .andExpect(request -> {
                    try {
                        text.set(WebPushCryptoTest.decryptAsBrowser(
                                ((MockClientHttpRequest) request).getBodyAsBytes(), browser, auth));
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                })
                .andRespond(withStatus(reply));
        return text;
    }

    @Test
    void newItemsArePushedOnceAsOneNotification() {
        silentApplications("Acme", "Globex");
        AtomicReference<String> text = expectPush(HttpStatus.CREATED);

        assertThat(at(NOON).sendNew(user.getId())).isEqualTo(2);
        assertThat(at(NOON.plusSeconds(900)).sendNew(user.getId())).isZero(); // nothing new: no call
        pushService.verify();

        assertThat(text.get()).contains("\"title\":\"2 things need your attention\"",
                "No news from Acme for 20 days", "No news from Globex for 20 days", "\"tag\":\"mailtracker-attention\"");
    }

    @Test
    void oneItemIsPushedOnItsOwn() {
        silentApplications("Acme");
        AtomicReference<String> text = expectPush(HttpStatus.CREATED);

        at(NOON).sendNew(user.getId());
        pushService.verify();

        assertThat(text.get()).contains("\"title\":\"No reply yet\"", "No news from Acme for 20 days.");
    }

    @Test
    void nothingIsPushedAtNightItWaitsForTheMorning() {
        silentApplications("Acme");
        Instant lateEvening = Instant.parse("2026-12-25T16:00:00Z"); // 21:30 in Colombo
        assertThat(at(lateEvening).sendNew(user.getId())).isZero();
        pushService.verify();

        expectPush(HttpStatus.CREATED);
        Instant nextMorning = Instant.parse("2026-12-26T03:00:00Z"); // 08:30
        assertThat(at(nextMorning).sendNew(user.getId())).isEqualTo(1);
        pushService.verify();
    }

    @Test
    void aBrowserThatUnsubscribedIsForgotten() {
        silentApplications("Acme");
        expectPush(HttpStatus.GONE);

        at(NOON).sendNew(user.getId());
        pushService.verify();
        assertThat(subscriptions.count()).isZero();
    }

    @Test
    void whenThePushServiceIsDownTheItemIsTriedAgain() {
        silentApplications("Acme");
        expectPush(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(at(NOON).sendNew(user.getId())).isZero();
        pushService.verify();
        assertThat(reminders.count()).isZero();
        assertThat(subscriptions.count()).isEqualTo(1);

        pushService.reset();
        expectPush(HttpStatus.CREATED);
        assertThat(at(NOON.plusSeconds(900)).sendNew(user.getId())).isEqualTo(1);
        pushService.verify();
    }

    @Test
    void anEndpointOutsideTheKnownPushServicesIsNeverCalled() {
        subscriptions.deleteAll();
        subscriptions.save(new PushSubscription(user.getId(), "https://169.254.169.254/computeMetadata/v1/",
                B64.encodeToString(WebPushCrypto.encodePoint((ECPublicKey) browser.getPublic())), B64.encodeToString(auth)));
        silentApplications("Acme");

        at(NOON).sendNew(user.getId());

        pushService.verify(); // no request was made
        assertThat(subscriptions.count()).isZero();
    }

    @Test
    void mistypedKeysTurnPushOffInsteadOfStoppingTheWorker() {
        assertThat(at(NOON, "not-a-key", "also-wrong").enabled()).isFalse();
    }

    @Test
    void pushIsOffWithoutVapidKeys() {
        silentApplications("Acme");

        PushService off = at(NOON, "", "");

        assertThat(off.enabled()).isFalse();
        assertThat(off.sendNew(user.getId())).isZero();
        pushService.verify();
    }
}
