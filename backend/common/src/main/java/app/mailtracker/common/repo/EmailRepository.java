package app.mailtracker.common.repo;

import app.mailtracker.common.domain.Email;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EmailRepository extends JpaRepository<Email, UUID> {

    boolean existsByAccountIdAndGmailMessageId(UUID accountId, String gmailMessageId);

    List<Email> findByAccountIdOrderByReceivedAtDesc(UUID accountId, Pageable page);

    long countByAccountId(UUID accountId);

    /** Emails still waiting to be sorted, newest first so recent mail is ready soonest. */
    List<Email> findByAccountIdAndProcessedAtIsNullOrderByReceivedAtDesc(UUID accountId, Pageable page);
}
