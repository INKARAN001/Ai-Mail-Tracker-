package app.mailtracker.worker.ai;

import app.mailtracker.worker.ai.Classification.Category;
import app.mailtracker.worker.reminders.DigestMessage;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The cheap first layer from the plan: senders and subjects that are certain enough to sort
 * without an AI call. Learned sender rules (from user corrections) will sit next to these.
 */
public final class FixedRules {

    private static final List<String> CODE_SUBJECTS = List.of(
            "is your code", "verification code", "one-time code", "one-time password", "security code", "login code");

    private FixedRules() {
    }

    public static Optional<Classification> match(String fromEmail, String subject) {
        String from = fromEmail == null ? "" : fromEmail.toLowerCase(Locale.ROOT);
        String localPart = from.contains("@") ? from.substring(0, from.indexOf('@')) : from;
        String subj = subject == null ? "" : subject.toLowerCase(Locale.ROOT);

        if (from.equals(DigestMessage.FROM_ADDRESS)) {
            return Optional.of(rule(Category.NOTIFICATION, 2, "Your daily digest from Ai Mail Tracker", false,
                    "Daily digest: what needs your attention"));
        }
        if (localPart.startsWith("mailer-daemon") || localPart.equals("postmaster")) {
            return Optional.of(rule(Category.BOUNCE, 5, "An email you sent was not delivered", true,
                    "Delivery failed" + (subject == null || subject.isBlank() ? "" : ": " + subject)));
        }
        if (from.equals("jobalerts-noreply@linkedin.com")) {
            return Optional.of(rule(Category.JOB_ALERT, 1, "Automatic LinkedIn job alert", false,
                    "LinkedIn job alert"));
        }
        if (CODE_SUBJECTS.stream().anyMatch(subj::contains)) {
            return Optional.of(rule(Category.CODE_SECURITY, 2, "One-time code, only useful for a few minutes", false,
                    "Sign-in or verification code"));
        }
        return Optional.empty();
    }

    private static Classification rule(Category category, int priority, String reason, boolean needsAction,
                                       String summary) {
        return new Classification(category, priority, reason, needsAction, false, summary, null, List.of(), "RULE");
    }
}
