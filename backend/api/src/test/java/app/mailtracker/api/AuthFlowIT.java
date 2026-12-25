package app.mailtracker.api;

import app.mailtracker.api.auth.AccountLinkService;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        // 32 zero bytes: test only.
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AuthFlowIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired AccountLinkService linker;
    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        accounts.deleteAll();
        users.deleteAll();
    }

    @Test
    void apiRejectsAnonymousCallsWith401() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void theDemoIsOffUnlessTurnedOn() throws Exception {
        mvc.perform(get("/api/v1/auth/demo")).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(post("/api/v1/auth/demo").with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void startRedirectsToGoogleWithOfflineAccessAndGmailScope() throws Exception {
        mvc.perform(get("/api/v1/auth/google/start"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/api/v1/oauth2/authorization/google"));

        mvc.perform(get("/api/v1/oauth2/authorization/google"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", allOf(
                        containsString("accounts.google.com"),
                        containsString("access_type=offline"),
                        not(containsString("prompt=consent")),
                        containsString("gmail.modify"),
                        containsString("/api/v1/auth/google/callback"))));
    }

    @Test
    void reconnectForcesTheConsentScreen() throws Exception {
        mvc.perform(get("/api/v1/auth/google/start").param("consent", "true"))
                .andExpect(header().string("Location", "/api/v1/oauth2/authorization/google?consent=true"));

        mvc.perform(get("/api/v1/oauth2/authorization/google").param("consent", "true"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", containsString("prompt=consent")));
    }

    @Test
    void sessionsAreStoredInPostgres() throws Exception {
        jdbc.update("DELETE FROM spring_session");

        // Starting sign-in saves the OAuth state in the session, so a session must be written.
        mvc.perform(get("/api/v1/oauth2/authorization/google")).andExpect(status().isFound());

        Integer sessions = jdbc.queryForObject("SELECT count(*) FROM spring_session", Integer.class);
        assertThat(sessions).isEqualTo(1);
    }

    @Test
    void linkingStoresTheRefreshTokenEncryptedAndKeepsItOnLaterSignIns() {
        var linked = linker.link("sub-1", "student@example.com", "A Student", "1//plain-refresh-token");
        var user = linked.user();
        assertThat(linked.hasRefreshToken()).isTrue();

        MailAccount account = accounts.findByUserId(user.getId()).orElseThrow();
        assertThat(account.getRefreshTokenEnc()).startsWith("v1:").doesNotContain("plain-refresh-token");
        assertThat(account.getStatus()).isEqualTo(MailAccount.Status.CONNECTED);

        String stored = account.getRefreshTokenEnc();
        assertThat(linker.link("sub-1", "student@example.com", "A Student", null).hasRefreshToken()).isTrue();
        assertThat(accounts.findByUserId(user.getId()).orElseThrow().getRefreshTokenEnc()).isEqualTo(stored);
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void aNewGoogleAccountCannotTakeOverAnEmailThatIsAlreadyLinked() {
        linker.link("sub-old", "reused@example.com", "Old Owner", "1//old-token");

        assertThatThrownBy(() -> linker.link("sub-new", "reused@example.com", "New Owner", "1//new-token"))
                .isInstanceOf(AccountLinkService.EmailInUseException.class);
        assertThat(users.count()).isEqualTo(1);
        assertThat(users.findByGoogleSubject("sub-old")).isPresent();
    }

    @Test
    void meReturnsTheSignedInUserButNeverTheToken() throws Exception {
        linker.link("sub-2", "me@example.com", "Me", "1//secret-token");

        mvc.perform(get("/api/v1/me").with(oidcLogin().idToken(t -> t.subject("sub-2"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("me@example.com"))
                .andExpect(jsonPath("$.account.status").value("CONNECTED"))
                .andExpect(jsonPath("$.account.hasRefreshToken").value(true))
                .andExpect(content().string(not(containsString("secret-token"))))
                .andExpect(content().string(not(containsString("v1:"))));
    }

    @Test
    void emailsListsOnlyTheSignedInUsersMailNewestFirst() throws Exception {
        UUID mine = accounts.findByUserId(linker.link("sub-3", "mine@example.com", "Mine", "rt-3").user().getId())
                .orElseThrow().getId();
        UUID theirs = accounts.findByUserId(linker.link("sub-4", "theirs@example.com", "Theirs", "rt-4").user().getId())
                .orElseThrow().getId();
        Instant t = Instant.parse("2026-12-20T10:00:00Z");
        emails.save(new Email(mine, "a", "ta", "hr@acme.com", "Acme", "Older", "s", t));
        emails.save(new Email(mine, "b", "tb", "hr@globex.com", "Globex", "Newer", "s", t.plusSeconds(60)));
        emails.save(new Email(theirs, "c", "tc", "x@y.com", null, "Not yours", "s", t.plusSeconds(120)));

        mvc.perform(get("/api/v1/emails").with(oidcLogin().idToken(tok -> tok.subject("sub-3"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].subject").value("Newer"))
                .andExpect(jsonPath("$[1].subject").value("Older"));
    }

    @Test
    void logoutNeedsCsrfAndReturns204() throws Exception {
        mvc.perform(post("/api/v1/auth/logout").with(oidcLogin())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/logout").with(oidcLogin()).with(csrf())).andExpect(status().isNoContent());
    }
}
