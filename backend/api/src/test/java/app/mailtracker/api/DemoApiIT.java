package app.mailtracker.api;

import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.ProcessEventRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
import app.mailtracker.common.repo.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "DEMO_ENABLED=true",
        "DEMO_MAX_PER_HOUR=3"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class DemoApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired TrackedProcessRepository cards;
    @Autowired ProcessEventRepository events;
    @Autowired DeadlineRepository deadlines;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        deadlines.deleteAll();
        events.deleteAll();
        emails.deleteAll();
        cards.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
    }

    /** Signs in as a new demo user and returns a way to send requests as that browser. */
    private Browser startDemo() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/auth/demo").with(csrf()))
                .andExpect(status().isNoContent())
                .andReturn();
        return new Browser(result.getResponse().getCookie("SESSION"),
                (MockHttpSession) result.getRequest().getSession(false));
    }

    private record Browser(Cookie cookie, MockHttpSession session) {
        MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request) {
            return cookie != null ? request.cookie(cookie) : request.session(session);
        }
    }

    @Test
    void theDemoSignsInWithASampleInboxAndBoard() throws Exception {
        mvc.perform(get("/api/v1/auth/demo")).andExpect(jsonPath("$.enabled").value(true));

        Browser browser = startDemo();

        mvc.perform(browser.as(get("/api/v1/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(jsonPath("$.name").value("Demo student"))
                .andExpect(jsonPath("$.account.lastSyncedAt").isNotEmpty());
        mvc.perform(browser.as(get("/api/v1/emails")))
                .andExpect(jsonPath("$.length()").value(17))
                .andExpect(jsonPath("$[*].sorted").value(hasItem(true)));
        mvc.perform(browser.as(get("/api/v1/processes?type=APPLICATION")))
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[?(@.company == 'Harbor Fintech')].stage").value("OFFER"))
                .andExpect(jsonPath("$[?(@.company == 'Lakeview Software')].emailCount").value(3))
                .andExpect(jsonPath("$[?(@.company == 'Bluefin Analytics')].nextDeadline.kind").value("TEST"))
                .andExpect(jsonPath("$[?(@.company == 'kestrel.example')].stage").value("NOT_DELIVERED"));

        // The demo board works like the real one.
        String cardId = cards.findAll().stream()
                .filter(c -> c.getCompany().equals("Northwind Labs")).findFirst().orElseThrow().getId().toString();
        mvc.perform(browser.as(patch("/api/v1/processes/" + cardId)).with(csrf())
                        .contentType("application/json").content("{\"stage\":\"INTERVIEW\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stage").value("INTERVIEW"));
    }

    @Test
    void eachVisitorGetsTheirOwnCopy() throws Exception {
        Browser first = startDemo();
        startDemo();

        assertThat(users.findAll()).hasSize(2).allMatch(u -> u.isDemo());
        assertThat(cards.findAll()).hasSize(12);
        mvc.perform(first.as(get("/api/v1/processes?type=APPLICATION"))).andExpect(jsonPath("$.length()").value(6));
    }

    @Test
    void startingADemoDeletesDemosOlderThanADay() throws Exception {
        startDemo();
        startDemo();
        // The first visitor came two days ago; the second an hour ago.
        List<User> before = users.findAll();
        jdbc.update("update users set created_at = now() - interval '2 days' where id = ?", before.get(0).getId());
        jdbc.update("update users set created_at = now() - interval '1 hour' where id = ?", before.get(1).getId());

        startDemo();

        assertThat(users.findAll()).hasSize(2).extracting(User::getId)
                .doesNotContain(before.get(0).getId()).contains(before.get(1).getId());
        assertThat(cards.findAll()).hasSize(12); // the old visitor's sample board went with them
    }

    @Test
    void demoUsersAreNeverSyncedWithGmail() throws Exception {
        startDemo();

        assertThat(accounts.findAll()).allMatch(a -> a.getRefreshTokenEnc() == null);
    }

    @Test
    void tooManyNewDemosInAnHourAreRefused() throws Exception {
        startDemo();
        startDemo();
        startDemo();

        mvc.perform(post("/api/v1/auth/demo").with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("DEMO_BUSY"));
    }

    @Test
    void startingTheDemoNeedsTheCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/auth/demo")).andExpect(status().isForbidden());
        assertThat(users.count()).isZero();
    }

    @Test
    void expiredDemoUsersAreDeletedWithAllTheirData() throws Exception {
        startDemo();

        int deleted = users.deleteDemoUsersCreatedBefore(Instant.now().plusSeconds(60));

        assertThat(deleted).isEqualTo(1);
        assertThat(emails.count()).isZero();
        assertThat(cards.count()).isZero();
        assertThat(deadlines.count()).isZero();
    }
}
