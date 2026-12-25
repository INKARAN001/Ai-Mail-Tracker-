package app.mailtracker.worker.sync;

/**
 * The sender from a From header such as {@code "Jane Doe" <jane@acme.com>}.
 * Gmail has already decoded any =?UTF-8?...?= encoding.
 */
public record Sender(String email, String name) {

    public static Sender parse(String header) {
        if (header == null || header.isBlank()) {
            return new Sender(null, null);
        }
        String value = header.trim();
        int open = value.lastIndexOf('<');
        int close = value.lastIndexOf('>');
        if (open >= 0 && close > open) {
            String email = value.substring(open + 1, close).trim();
            String name = value.substring(0, open).trim();
            if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
                name = name.substring(1, name.length() - 1).replace("\\\"", "\"").trim();
            }
            return new Sender(cut(email.toLowerCase(), 320), name.isEmpty() ? null : cut(name, 200));
        }
        return new Sender(cut(value.toLowerCase(), 320), null);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
