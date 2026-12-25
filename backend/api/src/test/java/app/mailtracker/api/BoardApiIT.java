package app.mailtracker.api;

import app.mailtracker.api.auth.AccountLinkService;
import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.TrackedProcess;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.ProcessEventRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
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

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class BoardApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final Instant T = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired AccountLinkService linker;
    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired TrackedProcessRepository cards;
    @Autowired ProcessEventRepository events;
    @Autowired DeadlineRepository deadlines;

    User me;
    User other;

    @BeforeEach
    void setUp() {
        deadlines.deleteAll();
        events.deleteAll();
        emails.deleteAll();
        cards.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        me = linker.link("sub-me", "me@example.com", "Me", "rt-me").user();
        other = linker.link("sub-other", "other@example.com", "Other", "rt-other").user();
    }

    static RequestPostProcessor as(String subject) {
        return oidcLogin().idToken(t -> t.subject(subject));
    }

    TrackedProcess card(User owner, String company, Stage stage) {
        return cards.save(new TrackedProcess(owner.getId(), company, null, "Intern", stage, "DIRECT", T));
    }

    @Test
    void theBoardShowsOnlyYourCardsWithTheirEmailCountAndNextDeadline() throws Exception {
        TrackedProcess acme = card(me, "Acme", Stage.INTERVIEW);
        card(other, "Secret Corp", Stage.APPLIED);
        UUID accountId = accounts.findByUserId(me.getId()).orElseThrow().getId();
        Email email = emails.save(new Email(accountId, "m1", "t1", "hr@acme.lk", "Acme HR", "Interview", "s", T));
        emails.markTracked(email.getId(), acme.getId(), T);
        Instant now = Instant.now();
        deadlines.save(new Deadline(me.getId(), email.getId(), acme.getId(), "Past test", now.minus(Duration.ofDays(1)),
                Deadline.Kind.TEST));
        deadlines.save(new Deadline(me.getId(), email.getId(), acme.getId(), "Later form", now.plus(Duration.ofDays(9)),
                Deadline.Kind.FORM));
        deadlines.save(new Deadline(me.getId(), email.getId(), acme.getId(), "Interview", now.plus(Duration.ofDays(2)),
                Deadline.Kind.INTERVIEW));

        mvc.perform(get("/api/v1/processes").with(as("sub-me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].company").value("Acme"))
                .andExpect(jsonPath("$[0].stage").value("INTERVIEW"))
                .andExpect(jsonPath("$[0].emailCount").value(1))
                .andExpect(jsonPath("$[0].nextDeadline.title").value("Interview"))
                .andExpect(jsonPath("$[0].nextDeadline.kind").value("INTERVIEW"));
    }

    @Test
    void addingByHandCreatesAManualCardAndRefusesTheSameCompanyTwice() throws Exception {
        mvc.perform(post("/api/v1/processes").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"company\":\"Ultra Aluminium (Pvt) Ltd\",\"role\":\"Intern\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stage").value("APPLIED"))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.appliedAt").isNotEmpty());

        mvc.perform(post("/api/v1/processes").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"company\":\"ULTRA ALUMINIUM\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMPANY_EXISTS"));

        mvc.perform(post("/api/v1/processes").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"company\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mvc.perform(post("/api/v1/processes").with(as("sub-me"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"company\":\"Needs CSRF\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void movingACardIsKeptInItsHistory() throws Exception {
        TrackedProcess card = card(me, "Acme", Stage.APPLIED);

        mvc.perform(patch("/api/v1/processes/{id}", card.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"INTERVIEW\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stage").value("INTERVIEW"))
                .andExpect(jsonPath("$.role").value("Intern"));

        mvc.perform(get("/api/v1/processes/{id}/events", card.getId()).with(as("sub-me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].fromStage").value("APPLIED"))
                .andExpect(jsonPath("$.events[0].toStage").value("INTERVIEW"))
                .andExpect(jsonPath("$.events[0].createdBy").value("USER"))
                .andExpect(jsonPath("$.emails").isArray())
                .andExpect(jsonPath("$.deadlines").isArray());
    }

    @Test
    void editsAreChecked() throws Exception {
        TrackedProcess acme = card(me, "Acme", Stage.APPLIED);
        card(me, "Globex", Stage.APPLIED);

        mvc.perform(patch("/api/v1/processes/{id}", acme.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"HIRED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_STAGE"));
        mvc.perform(patch("/api/v1/processes/{id}", acme.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BODY"));
        mvc.perform(patch("/api/v1/processes/{id}", acme.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"company\":\"Globex Ltd\"}"))
                .andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/processes/not-a-uuid").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(patch("/api/v1/processes/{id}", acme.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"company\":\"Acme Labs\",\"role\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.company").value("Acme Labs"))
                .andExpect(jsonPath("$.role").doesNotExist());
    }

    @Test
    void anotherUsersCardIsNotFound() throws Exception {
        TrackedProcess theirs = card(other, "Secret Corp", Stage.APPLIED);

        mvc.perform(patch("/api/v1/processes/{id}", theirs.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"REJECTED\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processes/{id}/events", theirs.getId()).with(as("sub-me")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processes")).andExpect(status().isUnauthorized());
    }
}
