package app.mailtracker.worker.sync;

import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.ai.ClassificationService;
import app.mailtracker.worker.board.ApplicationTracker;
import app.mailtracker.worker.push.PushService;
import app.mailtracker.worker.reminders.DigestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Checks every connected Gmail account on a fixed delay, then sorts the new emails, updates
 * the application board and, once a day, puts the digest in the inbox. A simple poll for the
 * MVP; Gmail push notifications through Pub/Sub can replace it later without changing
 * GmailSyncService. One failing account never stops the others. In a Cloud Run job
 * ({@code SYNC_RUN_ONCE=true}) RunOnce calls it once and exits instead of the timer.
 */
@Component
@ConditionalOnProperty(name = "mailtracker.sync.enabled", havingValue = "true", matchIfMissing = true)
public class SyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(SyncScheduler.class);
    private static final Duration DEMO_LIFETIME = Duration.ofDays(1);

    private final MailAccountRepository accounts;
    private final GmailSyncService sync;
    private final ClassificationService sorting;
    private final ApplicationTracker board;
    private final DigestService digest;
    private final PushService push;
    private final UserRepository users;
    private final Clock clock;

    public SyncScheduler(MailAccountRepository accounts, GmailSyncService sync, ClassificationService sorting,
                         ApplicationTracker board, DigestService digest, PushService push, UserRepository users,
                         Clock clock) {
        this.accounts = accounts;
        this.sync = sync;
        this.sorting = sorting;
        this.board = board;
        this.digest = digest;
        this.push = push;
        this.users = users;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "${mailtracker.sync.interval:PT5M}")
    public void syncAll() {
        deleteOldDemos();
        for (MailAccount account : accounts.findByStatusAndRefreshTokenEncIsNotNull(MailAccount.Status.CONNECTED)) {
            try {
                GmailSyncService.Result result = sync.sync(account);
                if (result.saved() > 0 || result.outcome() != GmailSyncService.Outcome.SYNCED) {
                    log.info("Account {}: {} ({} new emails)", account.getId(), result.outcome(), result.saved());
                }
                if (result.outcome() == GmailSyncService.Outcome.SYNCED) {
                    int sorted = sorting.sortPending(account);
                    int linked = board.trackPending(account);
                    if (sorted > 0 || linked > 0) {
                        log.info("Account {}: sorted {} emails, put {} on the board", account.getId(), sorted, linked);
                    }
                    // After sorting, so today's digest includes what just arrived.
                    if (digest.sendIfDue(account) == DigestService.Outcome.SENT) {
                        log.info("Account {}: daily digest put in the inbox", account.getId());
                    }
                    int pushed = push.sendNew(account.getUserId());
                    if (pushed > 0) {
                        log.info("Account {}: pushed {} new reminders to the browser", account.getId(), pushed);
                    }
                }
            } catch (RuntimeException e) {
                // Class and message only: never dump request details that could hold a token.
                log.warn("Sync failed for account {}: {}: {}", account.getId(),
                        e.getClass().getSimpleName(), e.getMessage());
            }
        }
    }

    /** "Try the demo" users last a day; the database cascades to their sample data. */
    private void deleteOldDemos() {
        try {
            int deleted = users.deleteDemoUsersCreatedBefore(clock.instant().minus(DEMO_LIFETIME));
            if (deleted > 0) {
                log.info("Deleted {} expired demo users", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Demo cleanup failed: {}: {}", e.getClass().getSimpleName(), e.getMessage());
        }
    }
}
