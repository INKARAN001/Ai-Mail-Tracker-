package app.mailtracker.common.repo;

import app.mailtracker.common.domain.MailAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MailAccountRepository extends JpaRepository<MailAccount, UUID> {

    Optional<MailAccount> findByUserId(UUID userId);

    /** Accounts the background sync can read: connected and holding a refresh token. */
    List<MailAccount> findByStatusAndRefreshTokenEncIsNotNull(MailAccount.Status status);

    /**
     * Saves sync progress without touching the token or status, so a sign-in that happens
     * while a sync is running is never overwritten.
     */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update MailAccount a set a.historyId = :historyId, a.lastSyncedAt = :at, a.updatedAt = :at"
            + " where a.id = :id")
    int recordSync(@Param("id") UUID id, @Param("historyId") long historyId, @Param("at") Instant at);

    /**
     * Marks the account as needing a new sign-in, but only if it still holds the token that
     * Google refused: a token stored by a newer sign-in stays usable.
     */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update MailAccount a set a.status = app.mailtracker.common.domain.MailAccount.Status.NEEDS_REAUTH,"
            + " a.updatedAt = :at where a.id = :id and a.refreshTokenEnc = :refreshTokenEnc")
    int markNeedsReauth(@Param("id") UUID id, @Param("refreshTokenEnc") String refreshTokenEnc,
                        @Param("at") Instant at);
}
