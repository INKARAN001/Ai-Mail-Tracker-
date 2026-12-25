package app.mailtracker.common.attention;

import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.Stage;
import app.mailtracker.common.domain.TrackedProcess;
import app.mailtracker.common.repo.DeadlineRepository;
import app.mailtracker.common.repo.TrackedProcessRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What needs the user's attention right now. The "Needs attention" panel and the daily digest
 * both use this, so they always agree:
 * <ul>
 *   <li>deadlines in the next two days that are not marked done,</li>
 *   <li>applications that bounced,</li>
 *   <li>open applications with no news for 14 days.</li>
 * </ul>
 * Snoozing a card hides its bounce and follow-up reminders until the snooze ends.
 */
@Component
public class Attention {

    public enum Kind { DEADLINE, BOUNCE, FOLLOW_UP }

    /** {@code at}: when the deadline is due, or when the card last had news. */
    public record Item(Kind kind, UUID processId, UUID deadlineId, String company, String role, String title,
                       Instant at) {}

    public static final Duration DEADLINE_WINDOW = Duration.ofDays(2);
    public static final Duration SILENCE = Duration.ofDays(14);

    private static final Set<Stage> WAITING_FOR_REPLY = Set.of(Stage.APPLIED, Stage.ASSESSMENT, Stage.INTERVIEW);

    private final DeadlineRepository deadlines;
    private final TrackedProcessRepository cards;

    public Attention(DeadlineRepository deadlines, TrackedProcessRepository cards) {
        this.deadlines = deadlines;
        this.cards = cards;
    }

    @Transactional(readOnly = true)
    public List<Item> forUser(UUID userId, Instant now) {
        List<TrackedProcess> all = cards.findByUserIdAndTypeOrderByLastActivityAtDesc(
                userId, TrackedProcess.Type.APPLICATION);
        Map<UUID, TrackedProcess> byId = all.stream()
                .collect(Collectors.toMap(TrackedProcess::getId, Function.identity()));
        List<Item> items = new ArrayList<>();

        for (Deadline d : deadlines.findByUserIdAndDoneFalseAndDueAtBetweenOrderByDueAtAsc(
                userId, now, now.plus(DEADLINE_WINDOW))) {
            TrackedProcess card = d.getProcessId() == null ? null : byId.get(d.getProcessId());
            items.add(new Item(Kind.DEADLINE, d.getProcessId(), d.getId(),
                    card == null ? null : card.getCompany(), card == null ? null : card.getRole(),
                    d.getTitle(), d.getDueAt()));
        }

        List<Item> bounces = new ArrayList<>();
        List<Item> silent = new ArrayList<>();
        for (TrackedProcess card : all) {
            if (card.getNextFollowUpAt() != null && card.getNextFollowUpAt().isAfter(now)) {
                continue; // snoozed
            }
            Instant last = card.getLastActivityAt();
            if (card.getStage() == Stage.NOT_DELIVERED) {
                bounces.add(item(Kind.BOUNCE, card, "An application email to " + card.getCompany()
                        + " was not delivered", last));
            } else if (WAITING_FOR_REPLY.contains(card.getStage()) && last != null
                    && last.isBefore(now.minus(SILENCE))) {
                silent.add(item(Kind.FOLLOW_UP, card, "No news from " + card.getCompany() + " for "
                        + Duration.between(last, now).toDays() + " days", last));
            }
        }
        bounces.sort(Comparator.comparing(Item::at, Comparator.nullsLast(Comparator.reverseOrder())));
        silent.sort(Comparator.comparing(Item::at));
        items.addAll(bounces);
        items.addAll(silent);
        return items;
    }

    private static Item item(Kind kind, TrackedProcess card, String title, Instant at) {
        return new Item(kind, card.getId(), null, card.getCompany(), card.getRole(), title, at);
    }
}
