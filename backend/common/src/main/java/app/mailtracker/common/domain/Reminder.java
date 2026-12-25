package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A reminder that went out. For now only the daily digest, so it is never sent twice. */
@Entity
@Table(name = "reminders")
public class Reminder {

    public enum Kind { DEADLINE, BOUNCE, FOLLOW_UP, DIGEST }

    /** GMAIL: put in the user's inbox. NONE: nothing needed attention, so nothing was sent. */
    public enum Channel { GMAIL, NONE }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "deadline_id")
    private UUID deadlineId;

    @Column(name = "process_id")
    private UUID processId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind;

    /** When it was due: for a digest, the user's digest time that day. */
    @Column(name = "send_at", nullable = false)
    private Instant sendAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Channel channel;

    protected Reminder() {
    }

    public static Reminder digest(UUID userId, Instant sendAt, Instant sentAt, Channel channel) {
        Reminder r = new Reminder();
        r.id = UUID.randomUUID();
        r.userId = userId;
        r.kind = Kind.DIGEST;
        r.sendAt = sendAt;
        r.sentAt = sentAt;
        r.channel = channel;
        return r;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public Kind getKind() { return kind; }
    public Instant getSendAt() { return sendAt; }
    public Instant getSentAt() { return sentAt; }
    public Channel getChannel() { return channel; }
}
