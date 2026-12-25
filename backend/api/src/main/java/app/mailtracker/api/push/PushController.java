package app.mailtracker.api.push;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.api.web.CurrentUser;
import app.mailtracker.common.domain.PushSubscription;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.push.PushEndpoints;
import app.mailtracker.common.repo.PushSubscriptionRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Browser notifications. The browser asks for the server's public key, subscribes with its push
 * service, then sends the subscription here. The worker sends the notifications.
 */
@RestController
@RequestMapping("/api/v1/push")
public class PushController {

    public record KeyView(boolean enabled, String publicKey) {}

    private static final String BASE64URL = "[A-Za-z0-9_-]+={0,2}";

    /** The browser's PushSubscription.toJSON(). */
    public record SubscribeRequest(@NotBlank @Size(max = 2048) String endpoint, @NotNull @Valid Keys keys) {
        public record Keys(@NotBlank @Size(max = 128) @Pattern(regexp = BASE64URL) String p256dh,
                           @NotBlank @Size(max = 64) @Pattern(regexp = BASE64URL) String auth) {}
    }

    public record UnsubscribeRequest(@NotBlank @Size(max = 2048) String endpoint) {}

    private final CurrentUser currentUser;
    private final PushSubscriptionRepository subscriptions;
    private final String publicKey;

    public PushController(CurrentUser currentUser, PushSubscriptionRepository subscriptions,
                          @Value("${mailtracker.push.public-key:}") String publicKey) {
        this.currentUser = currentUser;
        this.subscriptions = subscriptions;
        this.publicKey = publicKey.strip();
    }

    @GetMapping("/key")
    public KeyView key() {
        return new KeyView(!publicKey.isEmpty(), publicKey.isEmpty() ? null : publicKey);
    }

    /** POST /api/v1/push/subscribe. Saving the same browser again updates it. */
    @PostMapping("/subscribe")
    @Transactional
    public ResponseEntity<Void> subscribe(@AuthenticationPrincipal OidcUser principal,
                                          @Valid @RequestBody SubscribeRequest body) {
        User user = currentUser.require(principal);
        if (publicKey.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PUSH_OFF", "Notifications are not set up on this server");
        }
        if (user.isDemo()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DEMO", "The demo account can't get notifications");
        }
        if (!PushEndpoints.allowed(body.endpoint())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ENDPOINT", "Not a known browser push service");
        }
        subscriptions.findByEndpoint(body.endpoint()).ifPresentOrElse(
                s -> s.reassign(user.getId(), body.keys().p256dh(), body.keys().auth()),
                () -> subscriptions.save(new PushSubscription(user.getId(), body.endpoint(),
                        body.keys().p256dh(), body.keys().auth())));
        return ResponseEntity.noContent().build();
    }

    /** DELETE /api/v1/push/subscribe: this browser no longer wants notifications. */
    @DeleteMapping("/subscribe")
    public ResponseEntity<Void> unsubscribe(@AuthenticationPrincipal OidcUser principal,
                                            @Valid @RequestBody UnsubscribeRequest body) {
        subscriptions.deleteByEndpointAndUserId(body.endpoint(), currentUser.require(principal).getId());
        return ResponseEntity.noContent().build();
    }
}
