package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * One Gmail message, stored as headers and Gmail's short snippet only: never the full body.
 * The AI fields (category, priority, summary) are filled in later by the classifier.
 */
@Entity
@Table(name = "emails")
public class Email {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "gmail_message_id", nullable = false)
    private String gmailMessageId;

    @Column(name = "gmail_thread_id", nullable = false)
    private String gmailThreadId;

    @Column(name = "from_email")
    private String fromEmail;

    @Column(name = "from_name")
    private String fromName;

    private String subject;

    private String snippet;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    private String category;

    private Short priority;

    @Column(name = "priority_reason")
    private String priorityReason;

    @Column(name = "needs_action", nullable = false)
    private boolean needsAction;

    private String summary;

    /** The validated AI answer (or the reason it is missing), kept for the board and for checking accuracy. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ai_json")
    private String aiJson;

    @Column(name = "processed_at")
    private Instant processedAt;

    /** The board card this email belongs to, if any. */
    @Column(name = "process_id")
    private UUID processId;

    /** When the board step read this email. */
    @Column(name = "tracked_at")
    private Instant trackedAt;

    protected Email() {
    }

    public Email(UUID accountId, String gmailMessageId, String gmailThreadId, String fromEmail,
                 String fromName, String subject, String snippet, Instant receivedAt) {
        this.id = UUID.randomUUID();
        this.accountId = accountId;
        this.gmailMessageId = gmailMessageId;
        this.gmailThreadId = gmailThreadId;
        this.fromEmail = fromEmail;
        this.fromName = fromName;
        this.subject = subject;
        this.snippet = snippet;
        this.receivedAt = receivedAt;
    }

    /** Stores the sorting result. {@code category} is null when the email could not be sorted. */
    public void applySorting(String category, int priority, String priorityReason, boolean needsAction,
                             String summary, String aiJson, Instant at) {
        this.category = category;
        this.priority = (short) priority;
        this.priorityReason = priorityReason;
        this.needsAction = needsAction;
        this.summary = summary;
        this.aiJson = aiJson;
        this.processedAt = at;
    }

    public UUID getId() { return id; }
    public UUID getAccountId() { return accountId; }
    public String getGmailMessageId() { return gmailMessageId; }
    public String getGmailThreadId() { return gmailThreadId; }
    public String getFromEmail() { return fromEmail; }
    public String getFromName() { return fromName; }
    public String getSubject() { return subject; }
    public String getSnippet() { return snippet; }
    public Instant getReceivedAt() { return receivedAt; }
    public String getCategory() { return category; }
    public Short getPriority() { return priority; }
    public String getPriorityReason() { return priorityReason; }
    public String getAiJson() { return aiJson; }
    public boolean isNeedsAction() { return needsAction; }
    public String getSummary() { return summary; }
    public Instant getProcessedAt() { return processedAt; }
    public UUID getProcessId() { return processId; }
    public Instant getTrackedAt() { return trackedAt; }
}
