package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A card's history: it was created, or moved from one stage to another. */
@Entity
@Table(name = "process_events")
public class ProcessEvent {

    /** Who made the change. */
    public enum Actor { AI, RULE, USER }

    @Id
    private UUID id;

    @Column(name = "process_id", nullable = false)
    private UUID processId;

    /** The email that caused the change; null for changes the user made. */
    @Column(name = "email_id")
    private UUID emailId;

    /** Null when the card was created. */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_stage")
    private Stage fromStage;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_stage", nullable = false)
    private Stage toStage;

    @Enumerated(EnumType.STRING)
    @Column(name = "created_by", nullable = false)
    private Actor createdBy;

    /** When it happened: the email's arrival time for AI and rule changes. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ProcessEvent() {
    }

    public ProcessEvent(UUID processId, UUID emailId, Stage fromStage, Stage toStage, Actor createdBy, Instant at) {
        this.id = UUID.randomUUID();
        this.processId = processId;
        this.emailId = emailId;
        this.fromStage = fromStage;
        this.toStage = toStage;
        this.createdBy = createdBy;
        this.createdAt = at;
    }

    public UUID getId() { return id; }
    public UUID getProcessId() { return processId; }
    public UUID getEmailId() { return emailId; }
    public Stage getFromStage() { return fromStage; }
    public Stage getToStage() { return toStage; }
    public Actor getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
