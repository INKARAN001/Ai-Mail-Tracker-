package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mail_accounts")
public class MailAccount {

    public enum Status { CONNECTED, NEEDS_REAUTH, DISCONNECTED }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String provider = "GMAIL";

    @Column(name = "email_address", nullable = false)
    private String emailAddress;

    /** Encrypted with {@link app.mailtracker.common.crypto.TokenCipher}. Never log or return this. */
    @Column(name = "refresh_token_enc")
    private String refreshTokenEnc;

    @Column(name = "history_id")
    private Long historyId;

    @Column(name = "watch_expires_at")
    private Instant watchExpiresAt;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.CONNECTED;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MailAccount() {
    }

    public MailAccount(UUID userId, String emailAddress) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.emailAddress = emailAddress;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void updateRefreshToken(String encryptedToken) {
        this.refreshTokenEnc = encryptedToken;
        this.status = Status.CONNECTED;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getProvider() { return provider; }
    public String getEmailAddress() { return emailAddress; }
    public String getRefreshTokenEnc() { return refreshTokenEnc; }
    public Long getHistoryId() { return historyId; }
    public void setHistoryId(Long historyId) { this.historyId = historyId; }
    public Instant getWatchExpiresAt() { return watchExpiresAt; }
    public void setWatchExpiresAt(Instant watchExpiresAt) { this.watchExpiresAt = watchExpiresAt; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; this.updatedAt = Instant.now(); }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getLastSyncedAt() { return lastSyncedAt; }
}
