package app.mailtracker.common.repo;

import app.mailtracker.common.domain.Reminder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface ReminderRepository extends JpaRepository<Reminder, UUID> {

    boolean existsByUserIdAndKindAndSendAt(UUID userId, Reminder.Kind kind, Instant sendAt);
}
