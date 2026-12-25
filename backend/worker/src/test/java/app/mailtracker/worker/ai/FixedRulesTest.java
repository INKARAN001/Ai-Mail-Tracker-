package app.mailtracker.worker.ai;

import app.mailtracker.worker.ai.Classification.Category;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FixedRulesTest {

    @Test
    void bounceIsUrgentAndNeedsAction() {
        Classification c = FixedRules.match("MAILER-DAEMON@googlemail.com", "Delivery Status Notification (Failure)")
                .orElseThrow();
        assertThat(c.category()).isEqualTo(Category.BOUNCE);
        assertThat(c.priority()).isEqualTo(5);
        assertThat(c.needsAction()).isTrue();
        assertThat(c.source()).isEqualTo("RULE");
        assertThat(FixedRules.match("postmaster@acme.com", null)).isPresent();
    }

    @Test
    void linkedInJobAlertIsNoise() {
        Classification c = FixedRules.match("jobalerts-noreply@linkedin.com", "10 new jobs").orElseThrow();
        assertThat(c.category()).isEqualTo(Category.JOB_ALERT);
        assertThat(c.priority()).isEqualTo(1);
    }

    @Test
    void oneTimeCodeIsLowValue() {
        assertThat(FixedRules.match("no-reply@accounts.example", "482913 is your code"))
                .hasValueSatisfying(c -> assertThat(c.category()).isEqualTo(Category.CODE_SECURITY));
    }

    @Test
    void ourOwnDailyDigestIsNeverSentToTheAi() {
        Classification c = FixedRules.match("digest@mailtracker.invalid", "Ai Mail Tracker: 2 things need your attention today")
                .orElseThrow();
        assertThat(c.category()).isEqualTo(Category.NOTIFICATION);
        assertThat(c.application()).isNull();
    }

    @Test
    void everythingElseGoesToTheAi() {
        assertThat(FixedRules.match("careers@acme.com", "Your application to Acme")).isEmpty();
        assertThat(FixedRules.match("hr@acme.com", "Your coding challenge")).isEmpty();
        assertThat(FixedRules.match(null, null)).isEmpty();
    }
}
