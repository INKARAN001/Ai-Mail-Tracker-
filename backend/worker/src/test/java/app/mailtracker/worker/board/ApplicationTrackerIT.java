package app.mailtracker.worker.board;

import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.ProcessEvent;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(properties = {
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "mailtracker.sync.enabled=false",
        "spring.flyway.enabled=true"
})
@Testcontainers(disabledWithoutDocker = true)
class ApplicationTrackerIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static final Instant T = Instant.parse("2026-12-01T09:00:00Z");

    @Autowired ApplicationTracker tracker;
    @Autowired UserRepository users;
    @Autowired MailAccountRepository accounts;
    @Autowired EmailRepository emails;
    @Autowired TrackedProcessRepository cards;
    @Autowired ProcessEventRepository events;
    @Autowired DeadlineRepository deadlines;

    MailAccount account;
    User user;

    @BeforeEach
    void setUp() {
        deadlines.deleteAll();
        events.deleteAll();
        emails.deleteAll();
        cards.deleteAll();
        accounts.deleteAll();
        users.deleteAll();
        user = users.save(new User("sub-1", "student@example.com", "Student"));
        account = accounts.save(new MailAccount(user.getId(), "student@example.com"));
    }

    /** A sorted email, as the sorting step leaves it. */
    Email sorted(String id, String thread, String from, Instant receivedAt, String aiJson) {
        Email e = new Email(account.getId(), id, thread, from, null, "subject " + id, "snippet", receivedAt);
        e.applySorting("APPLICATION", 4, "reason", false, "summary", aiJson, receivedAt.plusSeconds(60));
        return emails.save(e);
    }

    static String application(String company, String stage, String deadlinesJson) {
        return "{\"source\":\"AI\",\"category\":\"APPLICATION\",\"priority\":4,\"priority_reason\":\"r\","
                + "\"needs_action\":false,\"from_real_person\":false,\"summary\":\"s\","
                + "\"application\":{\"company\":\"" + company + "\",\"role\":\"Intern\",\"stage\":\"" + stage + "\"},"
                + "\"deadlines\":" + deadlinesJson + "}";
    }

    static String noApplication(String category) {
        return "{\"source\":\"AI\",\"category\":\"" + category + "\",\"priority\":2,\"priority_reason\":\"r\","
                + "\"needs_action\":false,\"from_real_person\":true,\"summary\":\"s\",\"application\":null,\"deadlines\":[]}";
    }

    static String bounceTo(String domain) {
        return "{\"source\":\"RULE\",\"category\":\"BOUNCE\",\"priority\":5,\"priority_reason\":\"r\","
                + "\"needs_action\":true,\"from_real_person\":false,\"summary\":\"s\",\"application\":{\"company\":\""
                + domain + "\",\"role\":null,\"stage\":\"NOT_DELIVERED\",\"company_domain\":\"" + domain + "\"},\"deadlines\":[]}";
    }

    TrackedProcess onlyCard() {
        assertThat(cards.findAll()).hasSize(1);
        return cards.findAll().getFirst();
    }

    @Test
    void anApplicationEmailCreatesACardWithItsHistoryAndDeadline() {
        Email email = sorted("m1", "t1", "careers@ultra.lk", T, application("Ultra Aluminium (Pvt) Ltd", "APPLIED",
                "[{\"title\":\"Online assessment\",\"due_at\":\"2027-01-05T17:00:00+05:30\",\"kind\":\"TEST\"}]"));

        assertThat(tracker.trackPending(account)).isEqualTo(1);

        TrackedProcess card = onlyCard();
        assertThat(card.getCompany()).isEqualTo("Ultra Aluminium (Pvt) Ltd");
        assertThat(card.getCompanyKey()).isEqualTo("ultra aluminium");
        assertThat(card.getCompanyDomain()).isEqualTo("ultra.lk");
        assertThat(card.getRole()).isEqualTo("Intern");
        assertThat(card.getStage()).isEqualTo(Stage.APPLIED);
        assertThat(card.getSource()).isEqualTo("DIRECT");
        assertThat(card.getAppliedAt()).isEqualTo(T);
        assertThat(card.getLastActivityAt()).isEqualTo(T);
        assertThat(events.findByProcessIdOrderByCreatedAtAsc(card.getId())).singleElement().satisfies(ev -> {
            assertThat(ev.getFromStage()).isNull();
            assertThat(ev.getToStage()).isEqualTo(Stage.APPLIED);
            assertThat(ev.getCreatedBy()).isEqualTo(ProcessEvent.Actor.AI);
            assertThat(ev.getEmailId()).isEqualTo(email.getId());
        });
        assertThat(deadlines.findByProcessIdOrderByDueAtAsc(card.getId())).singleElement().satisfies(d -> {
            assertThat(d.getKind()).isEqualTo(Deadline.Kind.TEST);
            assertThat(d.getDueAt()).isEqualTo(Instant.parse("2027-01-05T11:30:00Z"));
            assertThat(d.getUserId()).isEqualTo(user.getId());
        });
        Email after = emails.findById(email.getId()).orElseThrow();
        assertThat(after.getProcessId()).isEqualTo(card.getId());
        assertThat(after.getTrackedAt()).isNotNull();
    }

    static String interviewAt(String dueAt) {
        return "[{\"title\":\"Interview\",\"due_at\":\"" + dueAt + "\",\"kind\":\"INTERVIEW\"}]";
    }

    List<Deadline> cardDeadlines() {
        return deadlines.findByProcessIdOrderByDueAtAsc(onlyCard().getId());
    }

    @Test
    void theSameInterviewInTwoEmailsIsSavedOnce() {
        sorted("m1", "t1", "hr@acme.com", T, application("Acme", "INTERVIEW", interviewAt("2026-12-10T10:00:00Z")));
        // A reminder the day before, a couple of minutes off.
        sorted("m2", "t2", "hr@acme.com", T.plusSeconds(86400 * 8), application("Acme", "INTERVIEW",
                interviewAt("2026-12-10T10:02:00Z")));

        tracker.trackPending(account);

        assertThat(cardDeadlines()).singleElement()
                .satisfies(d -> assertThat(d.getDueAt()).isEqualTo(Instant.parse("2026-12-10T10:00:00Z")));
    }

    @Test
    void twoDeadlinesOfTheSameKindInOneEmailAreBothKept() {
        sorted("m1", "t1", "hr@acme.com", T, application("Acme", "ASSESSMENT",
                "[{\"title\":\"Send your CV\",\"due_at\":\"2026-12-07T12:00:00Z\",\"kind\":\"FORM\"},"
                        + "{\"title\":\"Send your transcript\",\"due_at\":\"2026-12-11T12:00:00Z\",\"kind\":\"FORM\"}]"));

        tracker.trackPending(account);

        assertThat(cardDeadlines()).extracting(Deadline::getTitle, Deadline::getDueAt).containsExactly(
                tuple("Send your CV", Instant.parse("2026-12-07T12:00:00Z")),
                tuple("Send your transcript", Instant.parse("2026-12-11T12:00:00Z")));
    }

    @Test
    void anotherUpcomingInterviewFromANewConversationIsKeptAlongsideTheFirst() {
        sorted("m1", "t1", "hr@acme.com", T, application("Acme", "INTERVIEW", interviewAt("2026-12-10T10:00:00Z")));
        // A new email, not a reply: a second interview, not the first one moved.
        sorted("m2", "t2", "hr@acme.com", T.plusSeconds(86400 * 3), application("Acme", "INTERVIEW",
                interviewAt("2026-12-12T14:00:00Z")));

        tracker.trackPending(account);

        assertThat(cardDeadlines()).extracting(Deadline::getDueAt)
                .containsExactly(Instant.parse("2026-12-10T10:00:00Z"), Instant.parse("2026-12-12T14:00:00Z"));
    }

    @Test
    void aMovedInterviewMovesTheDeadlineInsteadOfAddingOne() {
        sorted("m1", "t1", "hr@acme.com", T, application("Acme", "INTERVIEW", interviewAt("2026-12-10T10:00:00Z")));
        Email moved = sorted("m2", "t1", "hr@acme.com", T.plusSeconds(86400 * 3), application("Acme", "INTERVIEW",
                interviewAt("2026-12-12T14:00:00Z")));

        tracker.trackPending(account);

        assertThat(cardDeadlines()).singleElement().satisfies(d -> {
            assertThat(d.getDueAt()).isEqualTo(Instant.parse("2026-12-12T14:00:00Z"));
            assertThat(d.getEmailId()).isEqualTo(moved.getId());
        });
    }

    @Test
    void anOldEmailFoundLaterDoesNotMoveTheDateBack() {
        sorted("m2", "t1", "hr@acme.com", T.plusSeconds(86400 * 3), application("Acme", "INTERVIEW",
                interviewAt("2026-12-12T14:00:00Z")));
        tracker.trackPending(account);
        // The first invitation, with the old date, turns up only now.
        sorted("m1", "t1", "hr@acme.com", T, application("Acme", "INTERVIEW", interviewAt("2026-12-10T10:00:00Z")));
        tracker.trackPending(account);

        assertThat(cardDeadlines()).singleElement()
                .satisfies(d -> assertThat(d.getDueAt()).isEqualTo(Instant.parse("2026-12-12T14:00:00Z")));
    }

    @Test
    void aSecondRoundAfterTheFirstHasHappenedIsANewDeadline() {
        sorted("m1", "t1", "hr@acme.com", T, application("Acme", "INTERVIEW", interviewAt("2026-12-03T10:00:00Z")));
        sorted("m2", "t2", "hr@acme.com", T.plusSeconds(86400 * 5), application("Acme", "INTERVIEW",
                interviewAt("2026-12-09T10:00:00Z")));

        tracker.trackPending(account);

        assertThat(cardDeadlines()).extracting(Deadline::getDueAt)
                .containsExactly(Instant.parse("2026-12-03T10:00:00Z"), Instant.parse("2026-12-09T10:00:00Z"));
    }

    @Test
    void aDeadlineOffTheBoardMentionedTwiceIsSavedOnce() {
        String exam = "{\"source\":\"AI\",\"category\":\"PERSON\",\"priority\":4,\"priority_reason\":\"r\","
                + "\"needs_action\":true,\"from_real_person\":true,\"summary\":\"s\",\"application\":null,"
                + "\"deadlines\":[{\"title\":\"Final exam\",\"due_at\":\"2026-12-15T04:00:00Z\",\"kind\":\"TEST\"}]}";
        sorted("m1", "t1", "registrar@uni.example", T, exam);
        sorted("m2", "t2", "registrar@uni.example", T.plusSeconds(86400), exam);

        tracker.trackPending(account);

        assertThat(deadlines.findAll()).singleElement().satisfies(d -> assertThat(d.getProcessId()).isNull());
    }

    @Test
    void newerEmailsMoveTheCardAndOlderOnesFoundLaterDoNot() {
        sorted("m1", "t1", "careers@acme.lk", T, application("Acme", "APPLIED", "[]"));
        sorted("m3", "t3", "careers@acme.lk", T.plusSeconds(7200), application("Acme", "INTERVIEW", "[]"));
        tracker.trackPending(account);

        // The sorter works newest first, so an older email can reach the board later.
        sorted("m2", "t2", "careers@acme.lk", T.plusSeconds(3600), application("Acme", "REJECTED", "[]"));
        tracker.trackPending(account);

        TrackedProcess card = onlyCard();
        assertThat(card.getStage()).isEqualTo(Stage.INTERVIEW);
        assertThat(card.getAppliedAt()).isEqualTo(T);
        assertThat(card.getLastActivityAt()).isEqualTo(T.plusSeconds(7200));
        assertThat(events.findByProcessIdOrderByCreatedAtAsc(card.getId()))
                .extracting(ProcessEvent::getFromStage, ProcessEvent::getToStage)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(null, Stage.APPLIED),
                        org.assertj.core.groups.Tuple.tuple(Stage.APPLIED, Stage.INTERVIEW));
        assertThat(emails.findByProcessIdOrderByReceivedAtDesc(card.getId())).hasSize(3);
    }

    @Test
    void namesAndDomainsFindTheSameCompanyButNotAnotherClientOfTheSameAgency() {
        sorted("m1", "t1", "careers@3cs.lk", T, application("3CS", "APPLIED", "[]"));
        sorted("m2", "t2", "hr@3cs.lk", T.plusSeconds(60), application("3CS Technologies", "ASSESSMENT", "[]"));
        sorted("m3", "t3", "jobs@agency.lk", T.plusSeconds(120), application("Dialog Axiata", "APPLIED", "[]"));
        sorted("m4", "t4", "jobs@agency.lk", T.plusSeconds(180), application("Mobitel", "APPLIED", "[]"));
        sorted("m5", "t5", "noreply@linkedin.com", T.plusSeconds(240), application("3cs (pvt) ltd", "INTERVIEW", "[]"));

        tracker.trackPending(account);

        List<TrackedProcess> all = cards.findByUserIdAndTypeOrderByLastActivityAtDesc(user.getId(),
                TrackedProcess.Type.APPLICATION);
        assertThat(all).extracting(TrackedProcess::getCompany).containsExactly("3CS", "Mobitel", "Dialog Axiata");
        assertThat(all.getFirst().getStage()).isEqualTo(Stage.INTERVIEW);
    }

    @Test
    void aBounceJoinsTheCardOfTheCompanyItWasSentToWithoutUndoingIt() {
        sorted("m1", "t1", "careers@3cs.lk", T, application("3CS", "APPLIED", "[]"));
        sorted("b1", "tb1", "mailer-daemon@googlemail.com", T.plusSeconds(60), bounceTo("3cs.lk"));
        sorted("b2", "tb2", "mailer-daemon@googlemail.com", T.plusSeconds(120), bounceTo("acme.lk"));

        tracker.trackPending(account);

        TrackedProcess threeCs = cards.findByUserIdAndTypeAndCompanyKey(user.getId(), TrackedProcess.Type.APPLICATION,
                "3cs").orElseThrow();
        assertThat(threeCs.getStage()).isEqualTo(Stage.APPLIED);
        assertThat(emails.findByProcessIdOrderByReceivedAtDesc(threeCs.getId())).hasSize(2);
        TrackedProcess acme = cards.findByUserIdAndTypeAndCompanyKey(user.getId(), TrackedProcess.Type.APPLICATION,
                "acme lk").orElseThrow();
        assertThat(acme.getStage()).isEqualTo(Stage.NOT_DELIVERED);
        assertThat(acme.getCompanyDomain()).isEqualTo("acme.lk");
        assertThat(events.findByProcessIdOrderByCreatedAtAsc(acme.getId()))
                .singleElement().satisfies(ev -> assertThat(ev.getCreatedBy()).isEqualTo(ProcessEvent.Actor.RULE));
    }

    @Test
    void aReplyInTheSameConversationJoinsTheCard() {
        sorted("m1", "thread-1", "recruiter@acme.lk", T, application("Acme", "INTERVIEW", "[]"));
        Email reply = sorted("m2", "thread-1", "recruiter@acme.lk", T.plusSeconds(600), noApplication("PERSON"));

        tracker.trackPending(account);

        TrackedProcess card = onlyCard();
        assertThat(emails.findById(reply.getId()).orElseThrow().getProcessId()).isEqualTo(card.getId());
        assertThat(card.getLastActivityAt()).isEqualTo(T.plusSeconds(600));
        assertThat(card.getStage()).isEqualTo(Stage.INTERVIEW);
    }

    @Test
    void otherEmailsAreReadOnceAndLeftOffTheBoard() {
        Email promo = sorted("p1", "tp", "deals@shop.lk", T, noApplication("PROMOTION"));
        Email unsorted = sorted("u1", "tu", "x@y.lk", T, "{\"source\":\"AI\",\"unsorted\":\"refusal:cyber\"}");

        assertThat(tracker.trackPending(account)).isZero();
        assertThat(tracker.trackPending(account)).isZero();

        assertThat(cards.count()).isZero();
        assertThat(emails.findById(promo.getId()).orElseThrow().getTrackedAt()).isNotNull();
        assertThat(emails.findById(unsorted.getId()).orElseThrow().getTrackedAt()).isNotNull();
        assertThat(emails.findByAccountIdAndProcessedAtIsNotNullAndTrackedAtIsNullOrderByReceivedAtAsc(
                account.getId(), org.springframework.data.domain.Pageable.unpaged())).isEmpty();
    }
}
