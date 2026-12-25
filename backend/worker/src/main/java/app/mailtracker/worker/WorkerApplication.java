package app.mailtracker.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Background worker. Polls Gmail for every connected account and stores new emails
 * (see {@link app.mailtracker.worker.sync.SyncScheduler}). The AI classifier comes next.
 */
@SpringBootApplication(scanBasePackages = "app.mailtracker")
@EntityScan("app.mailtracker.common.domain")
@EnableJpaRepositories("app.mailtracker.common.repo")
public class WorkerApplication {

    public static void main(String[] args) {
        SpringApplication.run(WorkerApplication.class, args);
    }
}
