package app.mailtracker.common.repo;

import app.mailtracker.common.domain.Deadline;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeadlineRepository extends JpaRepository<Deadline, UUID> {

    List<Deadline> findByUserIdAndDoneFalseAndDueAtAfterOrderByDueAtAsc(UUID userId, Instant after);

    List<Deadline> findByProcessIdOrderByDueAtAsc(UUID processId);

    List<Deadline> findByUserIdAndDoneFalseAndDueAtBetweenOrderByDueAtAsc(UUID userId, Instant from, Instant to);

    Optional<Deadline> findByIdAndUserId(UUID id, UUID userId);

    /** Deadlines not on any card (for example a university test), to spot the same one twice. */
    List<Deadline> findByUserIdAndProcessIdIsNullAndKindAndDueAtBetween(UUID userId, Deadline.Kind kind,
                                                                       Instant from, Instant to);
}
