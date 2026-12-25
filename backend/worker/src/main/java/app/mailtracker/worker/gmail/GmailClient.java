package app.mailtracker.worker.gmail;

import app.mailtracker.worker.config.WorkerProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The few Gmail API calls the sync needs, over plain HTTP. Every call takes the access token,
 * so this class holds no per-user state.
 */
@Component
public class GmailClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Profile(String emailAddress, String historyId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageRef(String id, String threadId, List<String> labelIds) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageList(List<MessageRef> messages, String nextPageToken) {
        public List<MessageRef> messagesOrEmpty() { return messages == null ? List.of() : messages; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Header(String name, String value) {}

    /** Base64url-encoded content of one MIME part. Large attachments have no data here, only an id. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Body(String data) {}

    /** One MIME part; multipart messages nest further parts inside. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(String mimeType, List<Header> headers, Body body, List<Payload> parts) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(String id, String threadId, List<String> labelIds, String snippet,
                          String internalDate, Payload payload) {

        public String header(String name) {
            if (payload == null || payload.headers() == null) return null;
            return payload.headers().stream()
                    .filter(h -> name.equalsIgnoreCase(h.name()))
                    .map(Header::value)
                    .findFirst().orElse(null);
        }

        public List<String> labelsOrEmpty() { return labelIds == null ? List.of() : labelIds; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageAdded(MessageRef message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record History(List<MessageAdded> messagesAdded) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HistoryList(List<History> history, String nextPageToken, String historyId) {
        public List<History> historyOrEmpty() { return history == null ? List.of() : history; }
    }

    private final RestClient http;

    public GmailClient(RestClient.Builder builder, WorkerProperties props) {
        this.http = builder.clone()
                .baseUrl(props.google().gmailApiUrl())
                .defaultStatusHandler(status -> status.value() == 401 || status.value() == 403, (req, res) -> {
                    String body = GoogleTokenClient.readBody(res.getBody());
                    // 403 is also used for some rate limits; those are worth retrying later.
                    if (body.contains("rateLimitExceeded")) {
                        throw new IllegalStateException("Gmail rate limit reached");
                    }
                    throw new GmailAccessRevokedException("Gmail refused access (HTTP " + res.getStatusCode().value() + ")");
                })
                .build();
    }

    public Profile profile(String accessToken) {
        return http.get().uri("/profile").headers(auth(accessToken)).retrieve().body(Profile.class);
    }

    /** One page of message ids matching a Gmail search, newest first. */
    public MessageList listMessages(String accessToken, String query, int pageSize, String pageToken) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("q", query);
        vars.put("size", pageSize);
        vars.put("page", pageToken == null ? "" : pageToken);
        String uri = pageToken == null
                ? "/messages?q={q}&maxResults={size}"
                : "/messages?q={q}&maxResults={size}&pageToken={page}";
        return http.get().uri(uri, vars).headers(auth(accessToken)).retrieve().body(MessageList.class);
    }

    /** Headers and snippet only (format=metadata): the body is never downloaded. */
    public Message message(String accessToken, String id) {
        return http.get()
                .uri("/messages/{id}?format=metadata&metadataHeaders=From&metadataHeaders=Subject", id)
                .headers(auth(accessToken))
                .retrieve()
                .body(Message.class);
    }

    /**
     * The whole message, so the AI step can read its text. The worker never stores the body:
     * only the AI's summary and extracted fields are kept.
     */
    public Message fullMessage(String accessToken, String id) {
        return http.get()
                .uri("/messages/{id}?format=full", id)
                .headers(auth(accessToken))
                .retrieve()
                .body(Message.class);
    }

    public record Inserted(String id) {}

    /**
     * Puts a message straight into the user's inbox, unread (messages.insert). Nothing is sent
     * over email, so there are no delivery or spam checks; gmail.modify allows it.
     */
    public Inserted insert(String accessToken, String rfc822) {
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(rfc822.getBytes(StandardCharsets.UTF_8));
        return http.post()
                .uri("/messages?internalDateSource=dateHeader")
                .headers(auth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("raw", raw, "labelIds", List.of("INBOX", "UNREAD")))
                .retrieve()
                .body(Inserted.class);
    }

    /**
     * Messages added since a history point.
     *
     * @throws HistoryExpiredException when Gmail no longer keeps history that old (about a week);
     *                                 the caller then reads the inbox again from scratch.
     */
    public HistoryList history(String accessToken, long startHistoryId, String pageToken) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("start", startHistoryId);
        vars.put("page", pageToken == null ? "" : pageToken);
        String uri = pageToken == null
                ? "/history?startHistoryId={start}&historyTypes=messageAdded"
                : "/history?startHistoryId={start}&historyTypes=messageAdded&pageToken={page}";
        return http.get().uri(uri, vars)
                .headers(auth(accessToken))
                .retrieve()
                .onStatus(status -> status.value() == 404, (req, res) -> {
                    throw new HistoryExpiredException();
                })
                .body(HistoryList.class);
    }

    private static java.util.function.Consumer<HttpHeaders> auth(String accessToken) {
        return h -> h.setBearerAuth(accessToken);
    }

    public static class HistoryExpiredException extends RuntimeException {
        public HistoryExpiredException() {
            super("Gmail history start point is too old");
        }
    }
}
