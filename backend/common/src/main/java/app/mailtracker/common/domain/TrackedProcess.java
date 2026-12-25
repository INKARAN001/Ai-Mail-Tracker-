package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One card on the board: a company the user applied to. (Called "process" in the plan and the
 * database, because the same table can track other processes later.)
 */
@Entity
@Table(name = "processes")
public class TrackedProcess {

    public enum Type { APPLICATION }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type = Type.APPLICATION;

    @Column(nullable = false)
    private String company;

    /** {@link CompanyNames#key} of {@link #company}; unique per user. */
    @Column(name = "company_key", nullable = false)
    private String companyKey;

    @Column(name = "company_domain")
    private String companyDomain;

    private String role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Stage stage;

    /** Where the application came from: LINKEDIN, ITPRO, WORKDAY, DIRECT, MANUAL... */
    private String source;

    @Column(name = "applied_at")
    private Instant appliedAt;

    @Column(name = "last_activity_at")
    private Instant lastActivityAt;

    @Column(name = "next_follow_up_at")
    private Instant nextFollowUpAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TrackedProcess() {
    }

    public TrackedProcess(UUID userId, String company, String companyDomain, String role, Stage stage,
                          String source, Instant activityAt) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        rename(company);
        this.companyDomain = companyDomain;
        this.role = role;
        this.stage = stage;
        this.source = source;
        this.lastActivityAt = activityAt;
        this.createdAt = Instant.now();
    }

    public void rename(String company) {
        this.company = company;
        this.companyKey = CompanyNames.key(company);
    }

    public void moveTo(Stage stage) { this.stage = stage; }

    /** Keeps the earliest date an application was confirmed. */
    public void noteApplied(Instant at) {
        if (appliedAt == null || at.isBefore(appliedAt)) appliedAt = at;
    }

    /** Keeps the latest activity. */
    public void noteActivity(Instant at) {
        if (lastActivityAt == null || at.isAfter(lastActivityAt)) lastActivityAt = at;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public Type getType() { return type; }
    public String getCompany() { return company; }
    public String getCompanyKey() { return companyKey; }
    public String getCompanyDomain() { return companyDomain; }
    public void setCompanyDomain(String companyDomain) { this.companyDomain = companyDomain; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    /** Hides this card's follow-up and bounce reminders until then. */
    public void snoozeUntil(Instant until) { this.nextFollowUpAt = until; }
    public Stage getStage() { return stage; }
    public String getSource() { return source; }
    public Instant getAppliedAt() { return appliedAt; }
    public Instant getLastActivityAt() { return lastActivityAt; }
    public Instant getNextFollowUpAt() { return nextFollowUpAt; }
    public Instant getCreatedAt() { return createdAt; }
}
