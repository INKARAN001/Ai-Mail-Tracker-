package app.mailtracker.worker.sync;

import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.worker.ai.ClassificationService;
import app.mailtracker.worker.board.ApplicationTracker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Checks every connected Gmail account on a fixed delay, then sorts the new emails and updates
 * the application board. A simple poll for the MVP; Gmail push notifications through Pub/Sub
 * can replace it later without changing GmailSyncService. One failing account never stops the
 * others.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "mailtracker.sync.enabled", havingValue = "true", matchIfMissing = true)
public class SyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(SyncScheduler.class);

    private final MailAccountRepository accounts;
    private final GmailSyncService sync;
    private final ClassificationService sorting;
    private final ApplicationTracker board;

    public SyncScheduler(MailAccountRepository accounts, GmailSyncService sync, ClassificationService sorting,
                         ApplicationTracker board) {
        this.accounts = accounts;
        this.sync = sync;
        this.sorting = sorting;
        this.board = board;
    }

    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "${mailtracker.sync.interval:PT5M}")
    public void syncAll() {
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
                }
            } catch (RuntimeException e) {
                // Class and message only: never dump request details that could hold a token.
                log.warn("Sync failed for account {}: {}: {}", account.getId(),
                        e.getClass().getSimpleName(), e.getMessage());
            }
        }
    }
}
