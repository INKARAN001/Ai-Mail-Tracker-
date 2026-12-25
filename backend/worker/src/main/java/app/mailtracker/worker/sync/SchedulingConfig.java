package app.mailtracker.worker.sync;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** The timer runs only for a long-running worker, not for a one-shot Cloud Run job. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "mailtracker.sync.run-once", havingValue = "false", matchIfMissing = true)
class SchedulingConfig {
}
