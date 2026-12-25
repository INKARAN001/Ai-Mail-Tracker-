package app.mailtracker.api.me;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    public record AccountView(String emailAddress, String status, boolean hasRefreshToken, Instant lastSyncedAt) {}

    public record MeView(UUID id, String email, String name, LocalTime digestTime, String timezone,
                         boolean autoCleanEnabled, boolean digestEnabled, boolean demo, AccountView account) {}

    /** PATCH /api/v1/me/settings. Only the fields sent change. */
    public record SettingsRequest(Boolean digestEnabled, LocalTime digestTime, @Size(max = 64) String timezone) {}

    private final UserRepository users;
    private final MailAccountRepository accounts;

    public MeController(UserRepository users, MailAccountRepository accounts) {
        this.users = users;
        this.accounts = accounts;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public MeView me(@AuthenticationPrincipal OidcUser principal) {
        return view(user(principal));
    }

    @PatchMapping("/settings")
    @Transactional
    public MeView updateSettings(@AuthenticationPrincipal OidcUser principal, @Valid @RequestBody SettingsRequest body) {
        User user = user(principal);
        if (body.timezone() != null) {
            try {
                user.setTimezone(ZoneId.of(body.timezone()).getId());
            } catch (DateTimeException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIMEZONE", "Unknown timezone: " + body.timezone());
            }
        }
        if (body.digestTime() != null) user.setDigestTime(body.digestTime().withSecond(0).withNano(0));
        if (body.digestEnabled() != null) user.setDigestEnabled(body.digestEnabled());
        return view(user);
    }

    private User user(OidcUser principal) {
        return users.findByGoogleSubject(principal.getSubject())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Sign in again"));
    }

    private MeView view(User user) {
        AccountView account = accounts.findByUserId(user.getId())
                .map(MeController::toView)
                .orElse(null);
        return new MeView(user.getId(), user.getEmail(), user.getName(), user.getDigestTime(),
                user.getTimezone(), user.isAutoCleanEnabled(), user.isDigestEnabled(), user.isDemo(), account);
    }

    /** The token itself never leaves the server; the browser only learns whether one exists. */
    private static AccountView toView(MailAccount a) {
        return new AccountView(a.getEmailAddress(), a.getStatus().name(), a.getRefreshTokenEnc() != null,
                a.getLastSyncedAt());
    }
}
