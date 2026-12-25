package app.mailtracker.worker.reminders;

import app.mailtracker.common.attention.Attention;
import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.Reminder;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.ReminderRepository;
import app.mailtracker.common.repo.UserRepository;
import app.mailtracker.worker.gmail.GmailClient;
import app.mailtracker.worker.gmail.GoogleTokenClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Once a day, at the user's digest time in their timezone, puts a digest of what needs their
 * attention into their Gmail inbox. Each worker run checks; the reminders table makes sure each
 * day's digest goes out once. Nothing is sent on a day when nothing needs attention.
 */
@Component
public class DigestService {

    public enum Outcome { OFF, NOT_YET, ALREADY_DONE, TOO_LATE, NOTHING_TO_SEND, SENT }

    /** A digest more than this late (the worker was down) is skipped, not sent in the evening. */
    static final Duration TOO_LATE = Duration.ofHours(12);

    private final UserRepository users;
    private final ReminderRepository reminders;
    private final Attention attention;
    private final GoogleTokenClient tokens;
    private final GmailClient gmail;
    private final TokenCipher cipher;
    private final Clock clock;
    private final String appUrl;

    public DigestService(UserRepository users, ReminderRepository reminders, Attention attention,
                         GoogleTokenClient tokens, GmailClient gmail, TokenCipher cipher, Clock clock,
                         @Value("${mailtracker.app-url:}") String appUrl) {
        this.users = users;
        this.reminders = reminders;
        this.attention = attention;
        this.tokens = tokens;
        this.gmail = gmail;
        this.cipher = cipher;
        this.clock = clock;
        this.appUrl = appUrl;
    }

    public Outcome sendIfDue(MailAccount account) {
        User user = users.findById(account.getUserId()).orElse(null);
        if (user == null || user.isDemo() || !user.isDigestEnabled()) {
            return Outcome.OFF;
        }
        ZoneId zone = zone(user.getTimezone());
        Instant now = clock.instant();
        Instant due = LocalDate.ofInstant(now, zone).atTime(user.getDigestTime()).atZone(zone).toInstant();
        if (now.isBefore(due)) {
            return Outcome.NOT_YET;
        }
        if (reminders.existsByUserIdAndKindAndSendAt(user.getId(), Reminder.Kind.DIGEST, due)) {
            return Outcome.ALREADY_DONE;
        }
        if (now.isAfter(due.plus(TOO_LATE))) {
            return claim(user, due, now, Reminder.Channel.NONE) == null ? Outcome.ALREADY_DONE : Outcome.TOO_LATE;
        }
        List<Attention.Item> items = attention.forUser(user.getId(), now);
        if (items.isEmpty()) {
            return claim(user, due, now, Reminder.Channel.NONE) == null ? Outcome.ALREADY_DONE : Outcome.NOTHING_TO_SEND;
        }

        // Claim the day first, so a second run at the same moment can't send it too.
        Reminder claimed = claim(user, due, now, Reminder.Channel.GMAIL);
        if (claimed == null) {
            return Outcome.ALREADY_DONE;
        }
        try {
            String token = tokens.accessToken(cipher.decrypt(account.getRefreshTokenEnc()));
            gmail.insert(token, DigestMessage.build(account.getEmailAddress(), items, zone, user.getDigestTime(),
                    now, appUrl));
        } catch (RuntimeException e) {
            reminders.delete(claimed); // try again on the next run
            throw e;
        }
        return Outcome.SENT;
    }

    private Reminder claim(User user, Instant due, Instant now, Reminder.Channel channel) {
        try {
            return reminders.saveAndFlush(Reminder.digest(user.getId(), due, now, channel));
        } catch (DataIntegrityViolationException e) {
            return null; // another run got there first
        }
    }

    private static ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException | NullPointerException e) {
            return ZoneOffset.UTC;
        }
    }
}
