package app.mailtracker.api.demo;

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
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Makes a fresh demo user with the sample inbox already sorted and on the board. */
@Component
class DemoSeeder {

    private final UserRepository users;
    private final MailAccountRepository accounts;
    private final EmailRepository emails;
    private final TrackedProcessRepository cards;
    private final ProcessEventRepository events;
    private final DeadlineRepository deadlines;

    DemoSeeder(UserRepository users, MailAccountRepository accounts, EmailRepository emails,
               TrackedProcessRepository cards, ProcessEventRepository events, DeadlineRepository deadlines) {
        this.users = users;
        this.accounts = accounts;
        this.emails = emails;
        this.cards = cards;
        this.events = events;
        this.deadlines = deadlines;
    }

    @Transactional
    User create(Instant now) {
        String id = UUID.randomUUID().toString();
        User user = users.save(User.demo("demo-" + id, "demo-" + id + "@demo.invalid", "Demo student"));
        // No refresh token, so the worker never tries to sync it with Gmail.
        MailAccount account = accounts.save(new MailAccount(user.getId(), "demo-" + id + "@demo.invalid"));

        Map<String, Email> saved = new HashMap<>();
        for (DemoData.SampleEmail sample : DemoData.EMAILS) {
            Instant at = now.minus(sample.ago());
            Email email = new Email(account.getId(), "demo-" + sample.key(), "demo-" + sample.key(),
                    sample.fromEmail(), sample.fromName(), sample.subject(), sample.snippet(), at);
            email.applySorting(sample.category(), sample.priority(), sample.priorityReason(),
                    sample.needsAction(), sample.summary(), null, at);
            saved.put(sample.key(), emails.save(email));
        }

        for (DemoData.SampleCard sample : DemoData.CARDS) {
            Email first = saved.get(sample.steps().getFirst().emailKey());
            TrackedProcess card = new TrackedProcess(user.getId(), sample.company(), sample.domain(),
                    sample.role(), sample.steps().getFirst().stage(), sample.source(), first.getReceivedAt());
            if (card.getStage() == Stage.APPLIED) card.noteApplied(first.getReceivedAt());
            card = cards.save(card); // save() returns the managed copy: later changes go to it

            Stage previous = null;
            for (DemoData.Step step : sample.steps()) {
                Email email = saved.get(step.emailKey());
                events.save(new ProcessEvent(card.getId(), email.getId(), previous, step.stage(),
                        ProcessEvent.Actor.AI, email.getReceivedAt()));
                card.moveTo(step.stage());
                card.noteActivity(email.getReceivedAt());
                emails.markTracked(email.getId(), card.getId(), now);
                previous = step.stage();
            }

            DemoData.SampleDeadline due = sample.deadline();
            if (due != null) {
                deadlines.save(new Deadline(user.getId(), saved.get(due.emailKey()).getId(), card.getId(),
                        due.title(), now.plus(due.dueIn()).truncatedTo(ChronoUnit.HOURS), due.kind()));
            }
        }
        // Emails outside any card are marked as looked at, like the worker would.
        saved.values().stream()
                .filter(e -> DemoData.CARDS.stream().flatMap(c -> c.steps().stream())
                        .noneMatch(s -> saved.get(s.emailKey()) == e))
                .forEach(e -> emails.markTracked(e.getId(), null, now));
        // Shows "last checked" on the page. Flush first: this update clears the session.
        accounts.flush();
        accounts.recordSync(account.getId(), 0L, now);
        return user;
    }
}
