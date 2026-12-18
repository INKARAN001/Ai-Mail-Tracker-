package app.mailtracker.common.repo;

import app.mailtracker.common.domain.MailAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MailAccountRepository extends JpaRepository<MailAccount, UUID> {

    Optional<MailAccount> findByUserId(UUID userId);
}
