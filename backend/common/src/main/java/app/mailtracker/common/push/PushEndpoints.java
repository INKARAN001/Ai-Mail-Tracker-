package app.mailtracker.common.push;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * The push services browsers use. The worker sends to whatever endpoint a browser registered,
 * so without this list anyone could make the server call any address (server-side request
 * forgery). Checked when a subscription is saved and again before each send.
 */
public final class PushEndpoints {

    private static final List<String> HOSTS = List.of(
            "fcm.googleapis.com",                // Chrome, Edge (Chromium), Opera, Samsung Internet
            "updates.push.services.mozilla.com", // Firefox
            "web.push.apple.com");               // Safari
    private static final List<String> HOST_SUFFIXES = List.of(
            ".push.apple.com",                   // Safari
            ".notify.windows.com");              // older Edge

    private PushEndpoints() {
    }

    public static boolean allowed(String endpoint) {
        if (endpoint == null || endpoint.length() > 2048) return false;
        try {
            URI uri = URI.create(endpoint);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return false;
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return HOSTS.contains(host) || HOST_SUFFIXES.stream().anyMatch(host::endsWith);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
