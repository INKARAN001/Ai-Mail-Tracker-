package app.mailtracker.worker.sync;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The timer runs only for a long-running worker: not for a one-shot Cloud Run job, and not
 * while the AI accuracy check (EVAL_LABELS) runs, so nothing syncs or sorts meanwhile.
 */
@Configuration
@EnableScheduling
@ConditionalOnExpression("!${mailtracker.sync.run-once:false} and '${mailtracker.eval.labels:}' == ''")
class SchedulingConfig {
}
