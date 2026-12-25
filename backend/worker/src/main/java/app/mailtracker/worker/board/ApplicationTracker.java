package app.mailtracker.worker.board;

import app.mailtracker.common.domain.CompanyNames;
import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.ProcessEvent;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.TrackedProcess;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.ProcessEventRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
import app.mailtracker.worker.ai.Classification;
import app.mailtracker.worker.ai.ClassificationParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds the application board from sorted emails: finds or creates the company's card, moves
 * it to a new stage when the email says so (see {@link StageRules}), links the email to it, and
 * saves any deadlines the email names.
 *
 * <p>It reads the sorting result kept in emails.ai_json, oldest email first, and reads each
 * email once. So it works the same for new mail and for mail sorted before the board existed.
 */
@Service
public class ApplicationTracker {

    private static final Logger log = LoggerFactory.getLogger(ApplicationTracker.class);

    static final int BATCH_SIZE = 500;
    /** Two mentions of a deadline this close together are the same deadline. */
    static final Duration SAME_TIME = Duration.ofMinutes(5);

    private final EmailRepository emails;
    private final TrackedProcessRepository cards;
    private final ProcessEventRepository events;
    private final DeadlineRepository deadlines;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ApplicationTracker(EmailRepository emails, TrackedProcessRepository cards, ProcessEventRepository events,
                              DeadlineRepository deadlines, PlatformTransactionManager txManager, Clock clock) {
        this.emails = emails;
        this.cards = cards;
        this.events = events;
        this.deadlines = deadlines;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /** @return how many emails were put on a card. */
    public int trackPending(MailAccount account) {
        List<Email> batch = emails.findByAccountIdAndProcessedAtIsNotNullAndTrackedAtIsNullOrderByReceivedAtAsc(
                account.getId(), PageRequest.of(0, BATCH_SIZE));
        int linked = 0;
        for (Email email : batch) {
            try {
                // One transaction per email: the card, its history, the deadlines and the link together.
                if (tx.execute(status -> track(account, email)) != null) {
                    linked++;
                }
            } catch (DataIntegrityViolationException e) {
                // The user renamed a card to this company at the same moment; try again next run.
                log.warn("Board update for email {} will be retried: {}", email.getId(), e.getMostSpecificCause().getMessage());
                break;
            }
        }
        return linked;
    }

    /** @return the id of the card the email was put on, or null. */
    private UUID track(MailAccount account, Email email) {
        Optional<Classification> result = read(email);
        Classification.Application app = result.map(Classification::application).orElse(null);
        ProcessEvent.Actor actor = result.map(c -> "RULE".equals(c.source()) ? ProcessEvent.Actor.RULE : ProcessEvent.Actor.AI)
                .orElse(ProcessEvent.Actor.AI);

        TrackedProcess card = findCard(account, email, app);
        if (app != null) {
            card = card == null ? create(account, email, app, actor) : update(card, email, app, actor);
        } else if (card != null) {
            card.noteActivity(email.getReceivedAt()); // a reply in the card's conversation
        }

        UUID cardId = card == null ? null : card.getId();
        result.ifPresent(c -> c.deadlines().forEach(d -> saveDeadline(account, email, cardId, d)));
        emails.markTracked(email.getId(), cardId, Instant.now(clock));
        return cardId;
    }

    /**
     * Saves a date an email names, unless the board already has it:
     * <ul>
     *   <li>the same kind of deadline at about the same time is the same one mentioned again;</li>
     *   <li>on the same card, a different time in the same Gmail conversation, for a deadline
     *       that was still to come when this email arrived, means the date was moved: the
     *       deadline moves too, if this email is newer than the one that set it (an old email
     *       found late never moves it back). Two dates in one email, or a date from another
     *       conversation, are separate deadlines;</li>
     *   <li>if the earlier date had already passed, this is a new round, so it is saved.</li>
     * </ul>
     */
    private void saveDeadline(MailAccount account, Email email, UUID cardId, Classification.Deadline found) {
        Instant due = found.dueAt().toInstant();
        Deadline.Kind kind = Deadline.Kind.valueOf(found.kind().name());

        if (cardId == null) {
            if (!deadlines.findByUserIdAndProcessIdIsNullAndKindAndDueAtBetween(
                    account.getUserId(), kind, due.minus(SAME_TIME), due.plus(SAME_TIME)).isEmpty()) {
                return;
            }
        } else {
            List<Deadline> sameKind = deadlines.findByProcessIdOrderByDueAtAsc(cardId).stream()
                    .filter(d -> d.getKind() == kind)
                    .toList();
            if (sameKind.stream().anyMatch(d -> Duration.between(d.getDueAt(), due).abs().compareTo(SAME_TIME) <= 0)) {
                return;
            }
            // Losing a deadline is worse than a repeated reminder, so a date only counts as moved
            // when a reply in the same Gmail conversation gives a new one. A deadline this same
            // email set ("CV by Monday, transcript by Friday") or one from another conversation
            // (a second interview) is a separate deadline.
            for (Deadline d : sameKind) {
                if (d.isDone() || !d.getDueAt().isAfter(email.getReceivedAt())
                        || d.getEmailId() == null || email.getId().equals(d.getEmailId())) {
                    continue;
                }
                Optional<Email> setBy = emails.findById(d.getEmailId());
                if (setBy.isEmpty() || email.getGmailThreadId() == null
                        || !email.getGmailThreadId().equals(setBy.get().getGmailThreadId())) {
                    continue;
                }
                if (!email.getReceivedAt().isBefore(setBy.get().getReceivedAt())) {
                    d.reschedule(found.title(), due, email.getId());
                }
                return; // moved, or an older email in the conversation found late: keep the newer date
            }
        }
        deadlines.save(new Deadline(account.getUserId(), email.getId(), cardId, found.title(), due, kind));
    }

    /**
     * Looks for the card in this order: the same Gmail conversation as an email already on a
     * card; the same company name; the same company email domain with a name that can belong
     * together ("3CS" and "3CS Technologies", both from careers@3cs.lk).
     */
    private TrackedProcess findCard(MailAccount account, Email email, Classification.Application app) {
        UUID userId = account.getUserId();
        String key = app == null ? null : CompanyNames.key(app.company());

        Optional<TrackedProcess> byThread = emails
                .findFirstByAccountIdAndGmailThreadIdAndProcessIdIsNotNullOrderByReceivedAtDesc(
                        account.getId(), email.getGmailThreadId())
                .flatMap(linked -> cards.findById(linked.getProcessId()))
                .filter(card -> key == null || CompanyNames.compatible(card.getCompanyKey(), key));
        if (byThread.isPresent() || app == null) {
            return byThread.orElse(null);
        }

        Optional<TrackedProcess> byName = cards.findByUserIdAndTypeAndCompanyKey(
                userId, TrackedProcess.Type.APPLICATION, key);
        if (byName.isPresent()) {
            return byName.get();
        }

        return companyDomain(email, app)
                .flatMap(domain -> cards.findByUserIdAndTypeAndCompanyDomain(
                                userId, TrackedProcess.Type.APPLICATION, domain).stream()
                        .filter(card -> CompanyNames.compatible(card.getCompanyKey(), key))
                        .findFirst())
                .orElse(null);
    }

    private TrackedProcess create(MailAccount account, Email email, Classification.Application app,
                                  ProcessEvent.Actor actor) {
        Instant at = email.getReceivedAt();
        TrackedProcess card = new TrackedProcess(account.getUserId(), app.company(),
                companyDomain(email, app).orElse(null), app.role(), app.stage(),
                CompanyNames.source(email.getFromEmail()), at);
        if (app.stage() == Stage.APPLIED) {
            card.noteApplied(at);
        }
        cards.save(card);
        events.save(new ProcessEvent(card.getId(), email.getId(), null, app.stage(), actor, at));
        return card;
    }

    private TrackedProcess update(TrackedProcess card, Email email, Classification.Application app,
                                  ProcessEvent.Actor actor) {
        Instant at = email.getReceivedAt();
        boolean newer = card.getLastActivityAt() == null || !at.isBefore(card.getLastActivityAt());
        StageRules.next(card.getStage(), app.stage(), newer).ifPresent(to -> {
            events.save(new ProcessEvent(card.getId(), email.getId(), card.getStage(), to, actor, at));
            card.moveTo(to);
        });
        if (app.stage() == Stage.APPLIED) {
            card.noteApplied(at);
        }
        card.noteActivity(at);
        if (card.getRole() == null && app.role() != null) {
            card.setRole(app.role());
        }
        if (card.getCompanyDomain() == null) {
            companyDomain(email, app).ifPresent(card::setCompanyDomain);
        }
        return card;
    }

    /** The bounce rule names the domain itself; otherwise it comes from the sender. */
    private static Optional<String> companyDomain(Email email, Classification.Application app) {
        return app.companyDomain() != null
                ? Optional.of(app.companyDomain())
                : CompanyNames.companyDomain(email.getFromEmail());
    }

    private static Optional<Classification> read(Email email) {
        if (email.getAiJson() == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(ClassificationParser.parse(email.getAiJson()));
        } catch (ClassificationParser.InvalidOutputException e) {
            return Optional.empty(); // left unsorted: nothing to put on the board
        }
    }
}
