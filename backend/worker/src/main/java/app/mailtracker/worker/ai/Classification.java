package app.mailtracker.worker.ai;

import app.mailtracker.common.domain.Stage;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * A sorted email, after validation: every value here is safe to store.
 *
 * @param source RULE when a fixed rule matched, AI when the model answered
 */
public record Classification(Category category, int priority, String priorityReason, boolean needsAction,
                             boolean fromRealPerson, String summary, Application application,
                             List<Deadline> deadlines, String source) {

    public enum Category { APPLICATION, JOB_ALERT, PERSON, NOTIFICATION, ORDER, CODE_SECURITY, PROMOTION, BOUNCE, OTHER }

    public enum DeadlineKind { TEST, INTERVIEW, FORM }

    /**
     * The job application this email is about. {@code role} may be null. {@code companyDomain}
     * is set only by the bounce rule, from the address that could not be reached.
     */
    public record Application(String company, String role, Stage stage, String companyDomain) {}

    public Classification withApplication(Application app) {
        return new Classification(category, priority, priorityReason, needsAction, fromRealPerson, summary, app,
                deadlines, source);
    }

    public record Deadline(String title, OffsetDateTime dueAt, DeadlineKind kind) {}
}
