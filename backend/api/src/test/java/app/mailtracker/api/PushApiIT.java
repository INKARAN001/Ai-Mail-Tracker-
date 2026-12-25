package app.mailtracker.api;

import app.mailtracker.api.auth.AccountLinkService;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.PushSubscriptionRepository;
import app.mailtracker.common.repo.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "VAPID_PUBLIC_KEY=BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PushApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final String FCM = "https://fcm.googleapis.com/fcm/send/abc";

    @Autowired MockMvc mvc;
    @Autowired AccountLinkService linker;
    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired PushSubscriptionRepository subscriptions;

    @BeforeEach
    void setUp() {
        subscriptions.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        linker.link("sub-me", "me@example.com", "Me", "rt-me");
        linker.link("sub-other", "other@example.com", "Other", "rt-other");
    }

    static RequestPostProcessor as(String subject) {
        return oidcLogin().idToken(t -> t.subject(subject));
    }

    static String subscription(String endpoint) {
        return "{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\"BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4\",\"auth\":\"BTBZMqHH6r4Tts7J_aSIgg\"}}";
    }

    @Test
    void theBrowserGetsThePublicKey() throws Exception {
        mvc.perform(get("/api/v1/push/key").with(as("sub-me")))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.publicKey").value(org.hamcrest.Matchers.startsWith("BP4z9")));
    }

    @Test
    void aBrowserSubscribesOnceAndCanUnsubscribe() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/push/subscribe").with(as("sub-me")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(subscription(FCM)))
                    .andExpect(status().isNoContent());
        }
        assertThat(subscriptions.findAll()).singleElement()
                .satisfies(s -> assertThat(s.getEndpoint()).isEqualTo(FCM));

        // Someone else can't remove it.
        mvc.perform(delete("/api/v1/push/subscribe").with(as("sub-other")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + FCM + "\"}"));
        assertThat(subscriptions.count()).isEqualTo(1);

        mvc.perform(delete("/api/v1/push/subscribe").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + FCM + "\"}"))
                .andExpect(status().isNoContent());
        assertThat(subscriptions.count()).isZero();
    }

    @Test
    void theSameBrowserSignedInAsSomeoneElseMovesToThem() throws Exception {
        mvc.perform(post("/api/v1/push/subscribe").with(as("sub-me")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(subscription(FCM)));
        mvc.perform(post("/api/v1/push/subscribe").with(as("sub-other")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(subscription(FCM)));

        assertThat(subscriptions.findAll()).singleElement().satisfies(s ->
                assertThat(s.getUserId()).isEqualTo(users.findByGoogleSubject("sub-other").orElseThrow().getId()));
    }

    @Test
    void onlyKnownPushServicesAreAccepted() throws Exception {
        mvc.perform(post("/api/v1/push/subscribe").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(subscription("https://169.254.169.254/computeMetadata/v1/")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ENDPOINT"));
        assertThat(subscriptions.count()).isZero();
    }

    @Test
    void subscribingNeedsSignInAndTheCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/push/subscribe").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(subscription(FCM))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/push/subscribe").with(as("sub-me"))
                .contentType(MediaType.APPLICATION_JSON).content(subscription(FCM))).andExpect(status().isForbidden());
    }
}
