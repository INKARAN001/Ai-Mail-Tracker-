package app.mailtracker.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Background worker. Polls Gmail for every connected account, sorts new emails, updates the
 * application board and sends reminders (see {@link app.mailtracker.worker.sync.SyncScheduler}).
 */
@SpringBootApplication(scanBasePackages = "app.mailtracker")
@EntityScan("app.mailtracker.common.domain")
@EnableJpaRepositories("app.mailtracker.common.repo")
public class WorkerApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(WorkerApplication.class);
        String labels = System.getenv("EVAL_LABELS");
        if (labels != null && !labels.isBlank()) {
            // The AI accuracy check (ai-testset) runs once and exits. No web port, so it can
            // run next to a worker that is already running.
            app.setWebApplicationType(WebApplicationType.NONE);
        }
        app.run(args);
    }
}
