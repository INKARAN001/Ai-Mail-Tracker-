package app.mailtracker.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    private String name;

    /** Google's stable account id ("sub" claim). Email addresses can change; this cannot. */
    @Column(name = "google_subject", nullable = false, unique = true)
    private String googleSubject;

    @Column(name = "digest_time", nullable = false)
    private LocalTime digestTime = LocalTime.of(7, 30);

    @Column(nullable = false)
    private String timezone = "Asia/Colombo";

    @Column(name = "auto_clean_enabled", nullable = false)
    private boolean autoCleanEnabled = false;

    /** Daily digest in the user's Gmail inbox, at digest_time in their timezone. */
    @Column(name = "digest_enabled", nullable = false)
    private boolean digestEnabled = true;

    /** A "Try the demo" visitor: sample data only, no Gmail, deleted after a day. */
    @Column(nullable = false)
    private boolean demo = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected User() {
    }

    public User(String googleSubject, String email, String name) {
        this.id = UUID.randomUUID();
        this.googleSubject = googleSubject;
        this.email = email;
        this.name = name;
        this.createdAt = Instant.now();
    }

    /** A demo visitor. The subject never collides with Google's, which are numeric. */
    public static User demo(String subject, String email, String name) {
        User user = new User(subject, email, name);
        user.demo = true;
        return user;
    }

    public UUID getId() { return id; }
    public boolean isDemo() { return demo; }
    public boolean isDigestEnabled() { return digestEnabled; }
    public void setDigestEnabled(boolean digestEnabled) { this.digestEnabled = digestEnabled; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getGoogleSubject() { return googleSubject; }
    public LocalTime getDigestTime() { return digestTime; }
    public void setDigestTime(LocalTime digestTime) { this.digestTime = digestTime; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public boolean isAutoCleanEnabled() { return autoCleanEnabled; }
    public void setAutoCleanEnabled(boolean autoCleanEnabled) { this.autoCleanEnabled = autoCleanEnabled; }
    public Instant getCreatedAt() { return createdAt; }
}
