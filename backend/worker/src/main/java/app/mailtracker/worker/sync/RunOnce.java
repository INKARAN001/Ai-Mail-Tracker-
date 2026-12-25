package app.mailtracker.worker.sync;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * One pass and exit, for a Cloud Run job that Cloud Scheduler starts every few minutes. That
 * costs far less than a worker that runs all day just to wait for its timer.
 */
@Component
@ConditionalOnProperty(name = "mailtracker.sync.run-once", havingValue = "true")
class RunOnce implements ApplicationRunner {

    private final SyncScheduler scheduler;
    private final ConfigurableApplicationContext context;

    RunOnce(SyncScheduler scheduler, ConfigurableApplicationContext context) {
        this.scheduler = scheduler;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        scheduler.syncAll();
        System.exit(SpringApplication.exit(context));
    }
}
