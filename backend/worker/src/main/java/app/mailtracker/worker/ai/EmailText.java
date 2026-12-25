package app.mailtracker.worker.ai;

import app.mailtracker.worker.gmail.GmailClient;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns a Gmail message into the short plain text the AI reads: the plain-text part (or the
 * HTML part without its tags), with quoted replies and the signature removed, cut to a limit.
 */
public final class EmailText {

    private static final Pattern HIDDEN_HTML = Pattern.compile("(?is)<(script|style|head)\\b.*?</\\1\\s*>");
    private static final Pattern LINE_BREAK_TAGS = Pattern.compile("(?i)<br\\s*/?>|</(p|div|li|tr|h[1-6])\\s*>");
    private static final Pattern TAGS = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern REPLY_HEADER = Pattern.compile("(?i)^(on .{3,200}wrote:|-+\\s*original message\\s*-+)$");

    private EmailText() {
    }

    public static String clean(GmailClient.Payload payload, int maxChars) {
        String plain = firstPart(payload, "text/plain");
        String text = plain != null ? plain : htmlToText(firstPart(payload, "text/html"));
        if (text == null) {
            return "";
        }
        List<String> kept = new ArrayList<>();
        for (String raw : text.replace("\r\n", "\n").split("\n", -1)) {
            String line = raw.strip();
            if (line.equals("--") || REPLY_HEADER.matcher(line).matches()) {
                break; // signature or the start of the quoted earlier message
            }
            if (line.startsWith(">")) {
                continue;
            }
            if (line.isEmpty() && (kept.isEmpty() || kept.getLast().isEmpty())) {
                continue;
            }
            kept.add(line.replaceAll("\\s+", " "));
        }
        String result = String.join("\n", kept).strip();
        return result.length() <= maxChars ? result : result.substring(0, maxChars);
    }

    /** The decoded text of the first part of a type, or null. */
    public static String partText(GmailClient.Payload payload, String mimeType) {
        return firstPart(payload, mimeType);
    }

    /** Depth-first search for the first part of a type, decoded. */
    private static String firstPart(GmailClient.Payload part, String mimeType) {
        if (part == null) {
            return null;
        }
        if (mimeType.equalsIgnoreCase(part.mimeType()) && part.body() != null && part.body().data() != null) {
            return decode(part.body().data());
        }
        if (part.parts() != null) {
            for (GmailClient.Payload child : part.parts()) {
                String found = firstPart(child, mimeType);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String decode(String base64Url) {
        try {
            return new String(Base64.getUrlDecoder().decode(base64Url), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String htmlToText(String html) {
        if (html == null) {
            return null;
        }
        String text = HIDDEN_HTML.matcher(html).replaceAll(" ");
        text = LINE_BREAK_TAGS.matcher(text).replaceAll("\n");
        text = TAGS.matcher(text).replaceAll(" ");
        return HtmlUtils.htmlUnescape(text).replace('\u00a0', ' ');
    }
}
