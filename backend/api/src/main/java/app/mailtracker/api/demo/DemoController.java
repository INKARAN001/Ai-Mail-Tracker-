package app.mailtracker.api.demo;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * POST /api/v1/auth/demo: "Try the demo". Makes a fresh demo user with a sample inbox and
 * signs the browser in as that user, with no Google account involved. Off unless
 * DEMO_ENABLED=true. Each visitor gets their own copy, so nobody sees anyone else's changes.
 */
@RestController
@RequestMapping("/api/v1/auth/demo")
public class DemoController {

    private static final Logger log = LoggerFactory.getLogger(DemoController.class);

    /** Demo users are deleted after this long (here and by the worker); sessions die with them. */
    static final Duration LIFETIME = Duration.ofDays(1);

    private final DemoSeeder seeder;
    private final UserRepository users;
    private final boolean enabled;
    private final int maxPerHour;
    private final Clock clock = Clock.systemUTC();
    private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public DemoController(DemoSeeder seeder, UserRepository users,
                          @Value("${mailtracker.demo.enabled:false}") boolean enabled,
                          @Value("${mailtracker.demo.max-per-hour:100}") int maxPerHour) {
        this.seeder = seeder;
        this.users = users;
        this.enabled = enabled;
        this.maxPerHour = maxPerHour;
    }

    public record Availability(boolean enabled) {}

    /** Lets the sign-in page show the "Try the demo" button only where the demo is on. */
    @GetMapping
    public Availability availability() {
        return new Availability(enabled);
    }

    @PostMapping
    public ResponseEntity<Void> start(HttpServletRequest request, HttpServletResponse response) {
        if (!enabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "The demo is not available here");
        }
        Instant now = clock.instant();
        deleteExpiredDemos(now);
        // A cap on new demo users keeps a script from filling the database.
        if (users.countByDemoTrueAndCreatedAtAfter(now.minus(Duration.ofHours(1))) >= maxPerHour) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DEMO_BUSY",
                    "The demo is busy right now. Please try again in a while.");
        }

        User user = seeder.create(now);
        OidcUser principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_DEMO")),
                new OidcIdToken("demo", now, now.plus(LIFETIME), Map.of(
                        "sub", user.getGoogleSubject(), "email", user.getEmail(), "name", user.getName())));

        // A new session id on sign-in, as Spring does for Google sign-in (stops session fixation).
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = holder.createEmptyContext();
        context.setAuthentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "demo"));
        holder.setContext(context);
        contexts.saveContext(context, request, response);
        return ResponseEntity.noContent().build();
    }

    /**
     * Deletes day-old demo users and, through the database, their sample data. The worker does
     * this too, but the free hosting runs no worker, so each new demo also tidies up.
     */
    private void deleteExpiredDemos(Instant now) {
        try {
            int deleted = users.deleteDemoUsersCreatedBefore(now.minus(LIFETIME));
            if (deleted > 0) {
                log.info("Deleted {} expired demo users", deleted);
            }
        } catch (RuntimeException e) {
            // Tidying up must never stop a visitor from trying the demo.
            log.warn("Demo cleanup failed: {}: {}", e.getClass().getSimpleName(), e.getMessage());
        }
    }
}
