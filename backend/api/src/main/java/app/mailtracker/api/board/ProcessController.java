package app.mailtracker.api.board;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.api.web.CurrentUser;
import app.mailtracker.common.domain.CompanyNames;
import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.ProcessEvent;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.TrackedProcess;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.ProcessEventRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** The application board: one card per company the user applied to. */
@RestController
@RequestMapping("/api/v1/processes")
public class ProcessController {

    public record DeadlineView(UUID id, String title, Instant dueAt, Deadline.Kind kind) {}

    public record CardView(UUID id, String company, String role, Stage stage, String source, Instant appliedAt,
                           Instant lastActivityAt, long emailCount, DeadlineView nextDeadline) {}

    public record CreateRequest(@NotBlank @Size(max = 200) String company, @Size(max = 200) String role,
                                String stage) {}

    /**
     * Every field is optional: only the ones sent change. An empty role clears it.
     * {@code snoozeDays} hides the card's follow-up and bounce reminders for that many days; 0 ends a snooze.
     */
    public record UpdateRequest(@Size(max = 200) String company, @Size(max = 200) String role, String stage,
                                @Min(0) @Max(90) Integer snoozeDays) {}

    public record EventView(Stage fromStage, Stage toStage, ProcessEvent.Actor createdBy, Instant at, UUID emailId) {}

    public record EmailView(UUID id, String fromName, String fromEmail, String subject, String summary,
                            String category, Instant receivedAt) {}

    public record HistoryView(List<EventView> events, List<EmailView> emails, List<DeadlineView> deadlines) {}

    private final CurrentUser currentUser;
    private final TrackedProcessRepository cards;
    private final ProcessEventRepository events;
    private final EmailRepository emails;
    private final DeadlineRepository deadlines;

    public ProcessController(CurrentUser currentUser, TrackedProcessRepository cards, ProcessEventRepository events,
                             EmailRepository emails, DeadlineRepository deadlines) {
        this.currentUser = currentUser;
        this.cards = cards;
        this.events = events;
        this.emails = emails;
        this.deadlines = deadlines;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<CardView> board(@AuthenticationPrincipal OidcUser principal,
                                @RequestParam(defaultValue = "APPLICATION") String type) {
        User user = currentUser.require(principal);
        if (!"APPLICATION".equals(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TYPE", "Only APPLICATION is supported");
        }
        List<TrackedProcess> list = cards.findByUserIdAndTypeOrderByLastActivityAtDesc(
                user.getId(), TrackedProcess.Type.APPLICATION);
        if (list.isEmpty()) {
            return List.of();
        }
        Map<UUID, Long> counts = emails.countByProcessIds(list.stream().map(TrackedProcess::getId).toList()).stream()
                .collect(Collectors.toMap(EmailRepository.CardEmailCount::getProcessId,
                        EmailRepository.CardEmailCount::getEmails));
        // Sorted soonest first, so the first deadline seen for a card is its next one.
        Map<UUID, Deadline> next = deadlines.findByUserIdAndDoneFalseAndDueAtAfterOrderByDueAtAsc(user.getId(), Instant.now())
                .stream()
                .filter(d -> d.getProcessId() != null)
                .collect(Collectors.toMap(Deadline::getProcessId, d -> d, (soonest, later) -> soonest));
        return list.stream()
                .map(card -> view(card, counts.getOrDefault(card.getId(), 0L), next.get(card.getId())))
                .toList();
    }

    @PostMapping
    @Transactional
    public ResponseEntity<CardView> add(@AuthenticationPrincipal OidcUser principal,
                                        @Valid @RequestBody CreateRequest body) {
        User user = currentUser.require(principal);
        String company = body.company().strip();
        Stage stage = body.stage() == null ? Stage.APPLIED : stage(body.stage());
        refuseDuplicate(user, company, null);
        Instant now = Instant.now();
        TrackedProcess card = new TrackedProcess(user.getId(), company, null, blankToNull(body.role()), stage,
                "MANUAL", now);
        if (stage == Stage.APPLIED) {
            card.noteApplied(now);
        }
        cards.save(card);
        events.save(new ProcessEvent(card.getId(), null, null, stage, ProcessEvent.Actor.USER, now));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(card, 0, null));
    }

    @PatchMapping("/{id}")
    @Transactional
    public CardView update(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID id,
                           @Valid @RequestBody UpdateRequest body) {
        User user = currentUser.require(principal);
        TrackedProcess card = owned(user, id);
        Instant now = Instant.now();
        if (body.company() != null) {
            String company = body.company().strip();
            if (company.isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "company must not be blank");
            }
            refuseDuplicate(user, company, card.getId());
            card.rename(company);
        }
        if (body.role() != null) {
            card.setRole(blankToNull(body.role()));
        }
        if (body.stage() != null) {
            Stage to = stage(body.stage());
            if (to != card.getStage()) {
                // The user can move a card anywhere; the move is kept in its history.
                events.save(new ProcessEvent(card.getId(), null, card.getStage(), to, ProcessEvent.Actor.USER, now));
                card.moveTo(to);
                card.noteActivity(now);
            }
        }
        if (body.snoozeDays() != null) {
            card.snoozeUntil(body.snoozeDays() == 0 ? null : now.plus(Duration.ofDays(body.snoozeDays())));
        }
        long emailCount = emails.countByProcessIds(List.of(card.getId())).stream()
                .mapToLong(EmailRepository.CardEmailCount::getEmails).sum();
        Deadline next = deadlines.findByProcessIdOrderByDueAtAsc(card.getId()).stream()
                .filter(d -> !d.isDone() && d.getDueAt().isAfter(now))
                .findFirst().orElse(null);
        return view(card, emailCount, next);
    }

    /** The card's history: stage changes, the emails linked to it, and its deadlines. */
    @GetMapping("/{id}/events")
    @Transactional(readOnly = true)
    public HistoryView history(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID id) {
        TrackedProcess card = owned(currentUser.require(principal), id);
        return new HistoryView(
                events.findByProcessIdOrderByCreatedAtAsc(card.getId()).stream()
                        .map(e -> new EventView(e.getFromStage(), e.getToStage(), e.getCreatedBy(), e.getCreatedAt(),
                                e.getEmailId()))
                        .toList(),
                emails.findByProcessIdOrderByReceivedAtDesc(card.getId()).stream()
                        .map(ProcessController::emailView)
                        .toList(),
                deadlines.findByProcessIdOrderByDueAtAsc(card.getId()).stream()
                        .map(ProcessController::deadlineView)
                        .toList());
    }

    /** Another user's card answers 404, the same as a card that does not exist. */
    private TrackedProcess owned(User user, UUID id) {
        return cards.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such card"));
    }

    private void refuseDuplicate(User user, String company, UUID exceptId) {
        cards.findByUserIdAndTypeAndCompanyKey(user.getId(), TrackedProcess.Type.APPLICATION, CompanyNames.key(company))
                .filter(existing -> !existing.getId().equals(exceptId))
                .ifPresent(existing -> {
                    throw new ApiException(HttpStatus.CONFLICT, "COMPANY_EXISTS",
                            "There is already a card for " + existing.getCompany());
                });
    }

    private static Stage stage(String value) {
        try {
            return Stage.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STAGE", "Unknown stage: " + value);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static CardView view(TrackedProcess c, long emailCount, Deadline next) {
        return new CardView(c.getId(), c.getCompany(), c.getRole(), c.getStage(), c.getSource(), c.getAppliedAt(),
                c.getLastActivityAt(), emailCount, next == null ? null : deadlineView(next));
    }

    private static DeadlineView deadlineView(Deadline d) {
        return new DeadlineView(d.getId(), d.getTitle(), d.getDueAt(), d.getKind());
    }

    private static EmailView emailView(Email e) {
        return new EmailView(e.getId(), e.getFromName(), e.getFromEmail(), e.getSubject(), e.getSummary(),
                e.getCategory(), e.getReceivedAt());
    }
}
