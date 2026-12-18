package app.mailtracker.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Background worker. Week 1: boots, connects to the database, exposes health.
 * Week 2 adds the Pub/Sub subscriber and Gmail sync; week 3 adds rules and the LLM step.
 */
@SpringBootApplication(scanBasePackages = "app.mailtracker")
@EntityScan("app.mailtracker.common.domain")
@EnableJpaRepositories("app.mailtracker.common.repo")
public class WorkerApplication {

    public static void main(String[] args) {
        SpringApplication.run(WorkerApplication.class, args);
    }
}
