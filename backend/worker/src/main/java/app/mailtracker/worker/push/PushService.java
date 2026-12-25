package app.mailtracker.worker.push;

import app.mailtracker.common.attention.Attention;
import app.mailtracker.common.domain.PushSubscription;
import app.mailtracker.common.domain.Reminder;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.push.PushEndpoints;
import app.mailtracker.common.repo.PushSubscriptionRepository;
import app.mailtracker.common.repo.ReminderRepository;
import app.mailtracker.common.repo.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Browser notifications for the same items as the digest, each item once: a new deadline, a new
 * bounce, a card that just reached 14 days of silence. Several new items at once become one
 * notification. Nothing is sent between 21:00 and 08:00 in the user's timezone; items wait for
 * the morning. Off until VAPID keys are configured.
 */
@Component
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    private static final LocalTime QUIET_ENDS = LocalTime.of(8, 0);
    private static final LocalTime QUIET_STARTS = LocalTime.of(21, 0);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final UserRepository users;
    private final PushSubscriptionRepository subscriptions;
    private final ReminderRepository reminders;
    private final Attention attention;
    private final RestClient http;
    private final Clock clock;
    private final WebPushCrypto.VapidKeys keys;
    private final String subject;
    private final String appUrl;

    public PushService(UserRepository users, PushSubscriptionRepository subscriptions, ReminderRepository reminders,
                       Attention attention, RestClient.Builder builder, Clock clock,
                       @Value("${mailtracker.push.public-key:}") String publicKey,
                       @Value("${mailtracker.push.private-key:}") String privateKey,
                       @Value("${mailtracker.push.subject:}") String subject,
                       @Value("${mailtracker.app-url:}") String appUrl) {
        this.users = users;
        this.subscriptions = subscriptions;
        this.reminders = reminders;
        this.attention = attention;
        this.http = builder.clone().build();
        this.clock = clock;
        this.keys = keys(publicKey, privateKey);
        this.subject = subject.isBlank() ? appUrl : subject;
        this.appUrl = appUrl.isBlank() ? "/" : appUrl;
    }

    public boolean enabled() {
        return keys != null;
    }

    /** Sends what is new for this user; returns how many items the notification covered. */
    public int sendNew(UUID userId) {
        if (keys == null) return 0;
        User user = users.findById(userId).orElse(null);
        if (user == null || user.isDemo()) return 0;
        List<PushSubscription> browsers = subscriptions.findByUserId(userId);
        if (browsers.isEmpty()) return 0;

        Instant now = clock.instant();
        ZoneId zone = zone(user.getTimezone());
        LocalTime local = LocalTime.ofInstant(now, zone);
        if (local.isBefore(QUIET_ENDS) || !local.isBefore(QUIET_STARTS)) return 0;

        // Claim each item first: a second run at the same moment then skips it.
        List<Attention.Item> fresh = new ArrayList<>();
        List<Reminder> claims = new ArrayList<>();
        for (Attention.Item item : attention.forUser(userId, now)) {
            Reminder claim = claim(userId, item, now);
            if (claim != null) {
                fresh.add(item);
                claims.add(claim);
            }
        }
        if (fresh.isEmpty()) return 0;

        byte[] payload = JSON.writeValueAsString(message(fresh, zone)).getBytes(StandardCharsets.UTF_8);
        int delivered = 0;
        int failed = 0;
        for (PushSubscription browser : browsers) {
            switch (send(browser, payload, now)) {
                case DELIVERED -> delivered++;
                case GONE -> subscriptions.delete(browser);
                case FAILED -> failed++;
            }
        }
        if (delivered == 0 && failed > 0) {
            reminders.deleteAll(claims); // every browser failed for now: try again on the next run
            return 0;
        }
        return delivered > 0 ? fresh.size() : 0;
    }

    private enum Delivery { DELIVERED, GONE, FAILED }

    private Delivery send(PushSubscription browser, byte[] payload, Instant now) {
        if (!PushEndpoints.allowed(browser.getEndpoint())) {
            return Delivery.GONE; // saved before the list changed, or tampered with: never call it
        }
        try {
            byte[] body = WebPushCrypto.encrypt(payload, WebPushCrypto.decode(browser.getP256dh()),
                    WebPushCrypto.decode(browser.getAuth()));
            http.post()
                    .uri(URI.create(browser.getEndpoint()))
                    .header("Authorization", WebPushCrypto.vapidAuthorization(browser.getEndpoint(), keys, subject, now))
                    .header("Content-Encoding", "aes128gcm")
                    .header("TTL", "86400")
                    .header("Urgency", "normal")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return Delivery.DELIVERED;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 404 || status == 410) {
                return Delivery.GONE; // the browser unsubscribed or the subscription expired
            }
            log.warn("Push to {} failed: HTTP {}", URI.create(browser.getEndpoint()).getHost(), status);
            return Delivery.FAILED;
        } catch (ResourceAccessException | IllegalArgumentException e) {
            log.warn("Push to {} failed: {}", URI.create(browser.getEndpoint()).getHost(), e.getClass().getSimpleName());
            return Delivery.FAILED;
        }
    }

    /** What the service worker shows: one item in full, or several as a short list. */
    static Map<String, String> message(List<Attention.Item> items, ZoneId zone) {
        Map<String, String> m = new LinkedHashMap<>();
        if (items.size() == 1) {
            Attention.Item i = items.getFirst();
            switch (i.kind()) {
                case DEADLINE -> {
                    m.put("title", i.title() + (i.company() == null ? "" : " (" + i.company() + ")"));
                    m.put("body", "Due " + WHEN.format(i.at().atZone(zone)));
                }
                case BOUNCE -> {
                    m.put("title", "Application not delivered");
                    m.put("body", i.title() + ". Check the address and send it again.");
                }
                case FOLLOW_UP -> {
                    m.put("title", "No reply yet");
                    m.put("body", i.title() + ". A short follow-up email can help.");
                }
            }
        } else {
            m.put("title", items.size() + " things need your attention");
            String list = items.stream().limit(3).map(Attention.Item::title).collect(Collectors.joining("\n"));
            m.put("body", items.size() > 3 ? list + "\nand " + (items.size() - 3) + " more" : list);
        }
        m.put("tag", "mailtracker-attention");
        return m;
    }

    private Reminder claim(UUID userId, Attention.Item item, Instant now) {
        Reminder.Kind kind = Reminder.Kind.valueOf(item.kind().name());
        Instant at = item.at() == null ? Instant.EPOCH : item.at();
        try {
            return reminders.saveAndFlush(Reminder.push(userId, kind, item.deadlineId(),
                    item.deadlineId() == null ? item.processId() : null, at, now));
        } catch (DataIntegrityViolationException e) {
            return null; // already pushed
        }
    }

    /** A missing or mistyped key turns push off; it never stops the worker (and so the sync) starting. */
    private static WebPushCrypto.VapidKeys keys(String publicKey, String privateKey) {
        if (publicKey.isBlank() || privateKey.isBlank()) return null;
        try {
            return WebPushCrypto.VapidKeys.parse(publicKey, privateKey);
        } catch (IllegalArgumentException e) {
            log.warn("Push notifications are off: the VAPID keys are not valid ({})", e.getMessage());
            return null;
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
