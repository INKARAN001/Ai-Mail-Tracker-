package app.mailtracker.worker.sync;

import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.worker.config.WorkerProperties;
import app.mailtracker.worker.gmail.GmailAccessRevokedException;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.util.HtmlUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Copies new Gmail messages into the emails table.
 *
 * <p>The first sync of an account reads the last {@code initialDays} days. After that, Gmail's
 * history API returns only what was added since the last sync. If that history has expired
 * (Gmail keeps about a week), the account is read again from scratch; messages already stored
 * are skipped.
 */
@Service
public class GmailSyncService {

    private static final Logger log = LoggerFactory.getLogger(GmailSyncService.class);

    /** Messages with any of these labels are not part of the inbox the app tracks. */
    private static final Set<String> SKIPPED_LABELS = Set.of("DRAFT", "SPAM", "TRASH", "CHAT");

    public enum Outcome { SYNCED, NEEDS_REAUTH }

    public record Result(Outcome outcome, int saved) {}

    private final GoogleTokenClient tokens;
    private final GmailClient gmail;
    private final TokenCipher cipher;
    private final MailAccountRepository accounts;
    private final EmailRepository emails;
    private final WorkerProperties.Sync settings;
    private final Clock clock;

    public GmailSyncService(GoogleTokenClient tokens, GmailClient gmail, TokenCipher cipher,
                            MailAccountRepository accounts, EmailRepository emails,
                            WorkerProperties props, Clock clock) {
        this.tokens = tokens;
        this.gmail = gmail;
        this.cipher = cipher;
        this.accounts = accounts;
        this.emails = emails;
        this.settings = props.sync();
        this.clock = clock;
    }

    public Result sync(MailAccount account) {
        try {
            String accessToken = tokens.accessToken(cipher.decrypt(account.getRefreshTokenEnc()));
            Batch batch;
            if (account.getHistoryId() == null) {
                batch = recentMessages(accessToken);
            } else {
                try {
                    batch = addedSince(accessToken, account.getHistoryId());
                } catch (GmailClient.HistoryExpiredException e) {
                    log.info("Gmail history expired for account {}; reading recent mail again", account.getId());
                    batch = recentMessages(accessToken);
                }
            }
            int saved = 0;
            for (String id : batch.messageIds()) {
                if (store(account, accessToken, id)) saved++;
            }
            accounts.recordSync(account.getId(), batch.historyId(), Instant.now(clock));
            return new Result(Outcome.SYNCED, saved);
        } catch (GmailAccessRevokedException e) {
            log.warn("Gmail access lost for account {}: {}", account.getId(), e.getMessage());
            accounts.markNeedsReauth(account.getId(), account.getRefreshTokenEnc(), Instant.now(clock));
            return new Result(Outcome.NEEDS_REAUTH, 0);
        }
    }

    /** Message ids to fetch, and the history point to continue from next time. */
    private record Batch(List<String> messageIds, long historyId) {}

    private Batch recentMessages(String accessToken) {
        // Read the history point first: anything arriving during the listing is picked up next time.
        long historyId = Long.parseLong(gmail.profile(accessToken).historyId());
        String query = "newer_than:" + settings.initialDays() + "d -in:chats -in:drafts";
        List<String> ids = new ArrayList<>();
        String pageToken = null;
        do {
            int pageSize = Math.min(100, settings.maxInitialMessages() - ids.size());
            GmailClient.MessageList page = gmail.listMessages(accessToken, query, pageSize, pageToken);
            page.messagesOrEmpty().forEach(m -> ids.add(m.id()));
            pageToken = page.nextPageToken();
        } while (pageToken != null && ids.size() < settings.maxInitialMessages());
        return new Batch(ids, historyId);
    }

    private Batch addedSince(String accessToken, long startHistoryId) {
        Set<String> ids = new LinkedHashSet<>();
        long latest = startHistoryId;
        String pageToken = null;
        do {
            GmailClient.HistoryList page = gmail.history(accessToken, startHistoryId, pageToken);
            for (GmailClient.History h : page.historyOrEmpty()) {
                if (h.messagesAdded() == null) continue;
                h.messagesAdded().forEach(added -> ids.add(added.message().id()));
            }
            if (page.historyId() != null) latest = Long.parseLong(page.historyId());
            pageToken = page.nextPageToken();
        } while (pageToken != null);
        return new Batch(new ArrayList<>(ids), latest);
    }

    /** @return whether a new row was written. */
    private boolean store(MailAccount account, String accessToken, String messageId) {
        if (emails.existsByAccountIdAndGmailMessageId(account.getId(), messageId)) {
            return false;
        }
        GmailClient.Message m;
        try {
            m = gmail.message(accessToken, messageId);
        } catch (HttpClientErrorException.NotFound e) {
            // Deleted for good before we fetched it (saving a draft replaces its message, for
            // example). Skip it: failing here would stop the history point moving forward, and
            // the same missing message would break every sync after this one.
            log.debug("Message {} is gone from Gmail; skipped", messageId);
            return false;
        }
        if (!tracked(m.labelsOrEmpty())) {
            return false;
        }
        Sender from = Sender.parse(m.header("From"));
        String snippet = m.snippet() == null ? null : HtmlUtils.htmlUnescape(m.snippet());
        Instant receivedAt = m.internalDate() == null
                ? Instant.now(clock)
                : Instant.ofEpochMilli(Long.parseLong(m.internalDate()));
        try {
            emails.save(new Email(account.getId(), m.id(), m.threadId(), from.email(), from.name(),
                    m.header("Subject"), snippet, receivedAt));
            return true;
        } catch (DataIntegrityViolationException e) {
            // Another sync stored the same message first.
            return false;
        }
    }

    /** Keeps received mail; drops drafts, spam, trash, chats and mail the user only sent. */
    static boolean tracked(List<String> labels) {
        if (labels.stream().anyMatch(SKIPPED_LABELS::contains)) return false;
        return !(labels.contains("SENT") && !labels.contains("INBOX"));
    }
}
