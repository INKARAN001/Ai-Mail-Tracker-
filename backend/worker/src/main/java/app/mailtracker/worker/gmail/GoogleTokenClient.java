package app.mailtracker.worker.gmail;

import app.mailtracker.worker.config.WorkerProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Swaps a stored refresh token for a short-lived access token. Tokens are never logged. */
@Component
public class GoogleTokenClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TokenResponse(@JsonProperty("access_token") String accessToken) {}

    private final RestClient http;
    private final WorkerProperties.Google google;

    public GoogleTokenClient(RestClient.Builder builder, WorkerProperties props) {
        this.google = props.google();
        this.http = builder.clone().build();
    }

    /** @throws GmailAccessRevokedException if Google says the refresh token is no longer valid. */
    public String accessToken(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", google.clientId());
        form.add("client_secret", google.clientSecret());
        form.add("refresh_token", refreshToken);
        form.add("grant_type", "refresh_token");

        TokenResponse response = http.post()
                .uri(google.tokenUri())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .onStatus(status -> status.value() == 400 || status.value() == 401, (req, res) -> {
                    String body = readBody(res.getBody());
                    // invalid_grant: revoked, expired, or the password was changed.
                    if (body.contains("invalid_grant")) {
                        throw new GmailAccessRevokedException("Google refused the refresh token (invalid_grant)");
                    }
                    throw new IllegalStateException("Token request failed with HTTP " + res.getStatusCode().value());
                })
                .body(TokenResponse.class);
        if (response == null || response.accessToken() == null) {
            throw new IllegalStateException("Token response had no access_token");
        }
        return response.accessToken();
    }

    static String readBody(java.io.InputStream in) {
        try (in) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
