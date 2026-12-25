package app.mailtracker.api.me;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.common.domain.MailAccount;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    public record AccountView(String emailAddress, String status, boolean hasRefreshToken, Instant lastSyncedAt) {}

    public record MeView(UUID id, String email, String name, LocalTime digestTime, String timezone,
                         boolean autoCleanEnabled, boolean demo, AccountView account) {}

    private final UserRepository users;
    private final MailAccountRepository accounts;

    public MeController(UserRepository users, MailAccountRepository accounts) {
        this.users = users;
        this.accounts = accounts;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public MeView me(@AuthenticationPrincipal OidcUser principal) {
        User user = users.findByGoogleSubject(principal.getSubject())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Sign in again"));
        AccountView account = accounts.findByUserId(user.getId())
                .map(MeController::toView)
                .orElse(null);
        return new MeView(user.getId(), user.getEmail(), user.getName(), user.getDigestTime(),
                user.getTimezone(), user.isAutoCleanEnabled(), user.isDemo(), account);
    }

    /** The token itself never leaves the server; the browser only learns whether one exists. */
    private static AccountView toView(MailAccount a) {
        return new AccountView(a.getEmailAddress(), a.getStatus().name(), a.getRefreshTokenEnc() != null,
                a.getLastSyncedAt());
    }
}
