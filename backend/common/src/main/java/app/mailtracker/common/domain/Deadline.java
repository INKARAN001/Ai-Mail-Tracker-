package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A date pulled out of an email: a test, an interview or a form to submit. */
@Entity
@Table(name = "deadlines")
public class Deadline {

    public enum Kind { TEST, INTERVIEW, FORM }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "email_id")
    private UUID emailId;

    @Column(name = "process_id")
    private UUID processId;

    @Column(nullable = false)
    private String title;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind;

    @Column(nullable = false)
    private boolean done;

    protected Deadline() {
    }

    public Deadline(UUID userId, UUID emailId, UUID processId, String title, Instant dueAt, Kind kind) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.emailId = emailId;
        this.processId = processId;
        this.title = title;
        this.dueAt = dueAt;
        this.kind = kind;
    }

    public void markDone() { this.done = true; }

    /** The date was moved: a newer email named a new time for the same test or interview. */
    public void reschedule(String title, Instant dueAt, UUID emailId) {
        this.title = title;
        this.dueAt = dueAt;
        this.emailId = emailId;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getEmailId() { return emailId; }
    public UUID getProcessId() { return processId; }
    public String getTitle() { return title; }
    public Instant getDueAt() { return dueAt; }
    public Kind getKind() { return kind; }
    public boolean isDone() { return done; }
}
