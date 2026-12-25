package app.mailtracker.worker.reminders;

import app.mailtracker.common.attention.Attention;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Writes the daily digest as a plain-text email (RFC 5322), ready for Gmail's messages.insert. */
public final class DigestMessage {

    /**
     * The digest's sender. The .invalid domain is reserved, so no real mail can come from it,
     * and the sorting rules use it to recognise the digest without asking the AI.
     */
    public static final String FROM_ADDRESS = "digest@mailtracker.invalid";

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);

    private DigestMessage() {
    }

    public static String subject(List<Attention.Item> items) {
        int n = items.size();
        return "Ai Mail Tracker: " + n + (n == 1 ? " thing needs" : " things need") + " your attention today";
    }

    public static String body(List<Attention.Item> items, ZoneId zone, LocalTime digestTime, String appUrl) {
        StringBuilder text = new StringBuilder("Hello,\n\nHere is what needs your attention today.\n");
        section(text, "DEADLINES", items, Attention.Kind.DEADLINE, i -> "- " + i.title()
                + (i.company() == null ? "" : " (" + i.company() + ")") + ": " + WHEN.format(i.at().atZone(zone)));
        section(text, "NOT DELIVERED", items, Attention.Kind.BOUNCE, i -> "- " + i.title()
                + (i.at() == null ? "" : " (" + DAY.format(i.at().atZone(zone)) + ")")
                + ". Check the address and send it again.");
        section(text, "NO REPLY FOR 14 DAYS", items, Attention.Kind.FOLLOW_UP, i -> "- " + i.title()
                + (i.role() == null ? "" : " (" + i.role() + ")") + ". A short, polite follow-up email can help.");
        text.append("\nOpen Ai Mail Tracker to mark things done or snooze them");
        text.append(appUrl == null || appUrl.isBlank() ? ".\n" : ": " + appUrl + "\n");
        text.append("\nYou get this email once a day at ").append(TIME.format(digestTime))
                .append(". You can change the time or turn it off in Settings.\n");
        return text.toString();
    }

    public static String build(String to, List<Attention.Item> items, ZoneId zone, LocalTime digestTime,
                               Instant now, String appUrl) {
        String body = body(items, zone, digestTime, appUrl);
        return "From: Ai Mail Tracker <" + FROM_ADDRESS + ">\r\n"
                + "To: <" + to + ">\r\n"
                + "Subject: " + encodedWord(subject(items)) + "\r\n"
                + "Date: " + DateTimeFormatter.RFC_1123_DATE_TIME.format(now.atZone(zone)) + "\r\n"
                + "Message-ID: <" + UUID.randomUUID() + "@mailtracker.invalid>\r\n"
                + "MIME-Version: 1.0\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n"
                + "Content-Transfer-Encoding: base64\r\n"
                + "\r\n"
                + Base64.getMimeEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8)) + "\r\n";
    }

    private static void section(StringBuilder text, String heading, List<Attention.Item> items, Attention.Kind kind,
                                java.util.function.Function<Attention.Item, String> line) {
        List<Attention.Item> mine = items.stream().filter(i -> i.kind() == kind).toList();
        if (mine.isEmpty()) return;
        text.append('\n').append(heading).append('\n');
        mine.forEach(i -> text.append(line.apply(i)).append('\n'));
    }

    /** Subjects are ASCII-only in the header; company names may not be. */
    private static String encodedWord(String s) {
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8)) + "?=";
    }
}
