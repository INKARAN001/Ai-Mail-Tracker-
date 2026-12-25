package app.mailtracker.api;

import app.mailtracker.api.auth.AccountLinkService;
import app.mailtracker.common.domain.Deadline;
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
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AttentionApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired AccountLinkService linker;
    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired TrackedProcessRepository cards;
    @Autowired ProcessEventRepository events;
    @Autowired DeadlineRepository deadlines;

    User me;
    TrackedProcess silent;
    TrackedProcess bounced;
    Deadline test;

    static RequestPostProcessor as(String subject) {
        return oidcLogin().idToken(t -> t.subject(subject));
    }

    @BeforeEach
    void setUp() {
        deadlines.deleteAll();
        events.deleteAll();
        emails.deleteAll();
        cards.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        me = linker.link("sub-me", "me@example.com", "Me", "rt-me").user();
        Instant now = Instant.now();
        silent = cards.save(new TrackedProcess(me.getId(), "Acme", null, "Intern", Stage.APPLIED, "DIRECT",
                now.minus(Duration.ofDays(20))));
        cards.save(new TrackedProcess(me.getId(), "Recent Co", null, null, Stage.APPLIED, "DIRECT",
                now.minus(Duration.ofDays(3))));
        cards.save(new TrackedProcess(me.getId(), "Closed Co", null, null, Stage.REJECTED, "DIRECT",
                now.minus(Duration.ofDays(30))));
        bounced = cards.save(new TrackedProcess(me.getId(), "kestrel.example", null, null, Stage.NOT_DELIVERED,
                "DIRECT", now.minus(Duration.ofDays(2))));
        TrackedProcess globex = cards.save(new TrackedProcess(me.getId(), "Globex", null, null, Stage.ASSESSMENT,
                "DIRECT", now.minus(Duration.ofDays(1))));
        test = deadlines.save(new Deadline(me.getId(), null, globex.getId(), "Online test",
                now.plus(Duration.ofHours(20)), Deadline.Kind.TEST));
        deadlines.save(new Deadline(me.getId(), null, globex.getId(), "Far away interview",
                now.plus(Duration.ofDays(10)), Deadline.Kind.INTERVIEW));

        User other = linker.link("sub-other", "other@example.com", "Other", "rt-other").user();
        cards.save(new TrackedProcess(other.getId(), "Not mine", null, null, Stage.NOT_DELIVERED, "DIRECT", now));
    }

    @Test
    void attentionListsDeadlinesThenBouncesThenSilentApplications() throws Exception {
        mvc.perform(get("/api/v1/attention").with(as("sub-me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].kind").value("DEADLINE"))
                .andExpect(jsonPath("$[0].title").value("Online test"))
                .andExpect(jsonPath("$[0].company").value("Globex"))
                .andExpect(jsonPath("$[1].kind").value("BOUNCE"))
                .andExpect(jsonPath("$[1].company").value("kestrel.example"))
                .andExpect(jsonPath("$[2].kind").value("FOLLOW_UP"))
                .andExpect(jsonPath("$[2].title").value("No news from Acme for 20 days"));
    }

    @Test
    void snoozingACardHidesItsReminderUntilTheSnoozeEnds() throws Exception {
        mvc.perform(patch("/api/v1/processes/" + silent.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"snoozeDays\":7}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/attention").with(as("sub-me")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.kind == 'FOLLOW_UP')]").isEmpty());
        assertThat(cards.findById(silent.getId()).orElseThrow().getNextFollowUpAt())
                .isBetween(Instant.now().plus(Duration.ofDays(6)), Instant.now().plus(Duration.ofDays(8)));

        mvc.perform(patch("/api/v1/processes/" + silent.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"snoozeDays\":0}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/attention").with(as("sub-me"))).andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void snoozeIsLimitedTo90Days() throws Exception {
        mvc.perform(patch("/api/v1/processes/" + silent.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"snoozeDays\":365}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aDeadlineMarkedDoneLeavesTheListAndTheCard() throws Exception {
        mvc.perform(patch("/api/v1/deadlines/" + test.getId()).with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"done\":true}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/attention").with(as("sub-me")))
                .andExpect(jsonPath("$[?(@.kind == 'DEADLINE')]").isEmpty());
        mvc.perform(get("/api/v1/processes?type=APPLICATION").with(as("sub-me")))
                .andExpect(jsonPath("$[?(@.company == 'Globex')].nextDeadline.title").value("Far away interview"));
    }

    @Test
    void nobodyCanTouchAnotherUsersDeadline() throws Exception {
        mvc.perform(patch("/api/v1/deadlines/" + test.getId()).with(as("sub-other")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"done\":true}"))
                .andExpect(status().isNotFound());
        assertThat(deadlines.findById(test.getId()).orElseThrow().isDone()).isFalse();
    }

    @Test
    void digestSettingsCanBeChanged() throws Exception {
        mvc.perform(get("/api/v1/me").with(as("sub-me")))
                .andExpect(jsonPath("$.digestEnabled").value(true))
                .andExpect(jsonPath("$.digestTime").value("07:30:00"));

        mvc.perform(patch("/api/v1/me/settings").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"digestEnabled\":false,\"digestTime\":\"18:45\",\"timezone\":\"Europe/London\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.digestEnabled").value(false))
                .andExpect(jsonPath("$.timezone").value("Europe/London"));

        User saved = users.findById(me.getId()).orElseThrow();
        assertThat(saved.getDigestTime()).isEqualTo(LocalTime.of(18, 45));
        assertThat(saved.isDigestEnabled()).isFalse();
    }

    @Test
    void anUnknownTimezoneIsRefused() throws Exception {
        mvc.perform(patch("/api/v1/me/settings").with(as("sub-me")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"timezone\":\"Mars/Base\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIMEZONE"));
    }
}
