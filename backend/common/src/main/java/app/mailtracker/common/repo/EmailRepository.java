package app.mailtracker.common.repo;

import app.mailtracker.common.domain.Email;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmailRepository extends JpaRepository<Email, UUID> {

    boolean existsByAccountIdAndGmailMessageId(UUID accountId, String gmailMessageId);

    List<Email> findByAccountIdOrderByReceivedAtDesc(UUID accountId, Pageable page);

    long countByAccountId(UUID accountId);

    /** Emails still waiting to be sorted, newest first so recent mail is ready soonest. */
    List<Email> findByAccountIdAndProcessedAtIsNullOrderByReceivedAtDesc(UUID accountId, Pageable page);

    /** Sorted emails the board step has not read yet, oldest first so cards follow the real order. */
    List<Email> findByAccountIdAndProcessedAtIsNotNullAndTrackedAtIsNullOrderByReceivedAtAsc(
            UUID accountId, Pageable page);

    /** An email in the same Gmail conversation that already belongs to a card. */
    Optional<Email> findFirstByAccountIdAndGmailThreadIdAndProcessIdIsNotNullOrderByReceivedAtDesc(
            UUID accountId, String gmailThreadId);

    List<Email> findByProcessIdOrderByReceivedAtDesc(UUID processId);

    interface CardEmailCount {
        UUID getProcessId();
        long getEmails();
    }

    @Query("select e.processId as processId, count(e) as emails from Email e"
            + " where e.processId in :processIds group by e.processId")
    List<CardEmailCount> countByProcessIds(@Param("processIds") Collection<UUID> processIds);

    /** Links an email to a card (or to none) and marks it as read by the board step. */
    @Modifying(flushAutomatically = true)
    @Transactional
    @Query("update Email e set e.processId = :processId, e.trackedAt = :at where e.id = :id")
    int markTracked(@Param("id") UUID id, @Param("processId") UUID processId, @Param("at") Instant at);
}
