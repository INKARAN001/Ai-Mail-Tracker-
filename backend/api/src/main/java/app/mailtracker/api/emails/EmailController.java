package app.mailtracker.api.emails;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.common.domain.Email;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.EmailRepository;
import app.mailtracker.common.repo.MailAccountRepository;
import app.mailtracker.common.repo.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The signed-in user's synced emails, newest first. */
@RestController
@RequestMapping("/api/v1/emails")
public class EmailController {

    public record EmailView(UUID id, String fromEmail, String fromName, String subject, String snippet,
                            Instant receivedAt, String category, Short priority, String priorityReason,
                            boolean needsAction, String summary, boolean sorted) {}

    private final UserRepository users;
    private final MailAccountRepository accounts;
    private final EmailRepository emails;

    public EmailController(UserRepository users, MailAccountRepository accounts, EmailRepository emails) {
        this.users = users;
        this.accounts = accounts;
        this.emails = emails;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EmailView> list(@AuthenticationPrincipal OidcUser principal,
                                @RequestParam(defaultValue = "50") int limit) {
        User user = users.findByGoogleSubject(principal.getSubject())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Sign in again"));
        int size = Math.clamp(limit, 1, 200);
        return accounts.findByUserId(user.getId())
                .map(a -> emails.findByAccountIdOrderByReceivedAtDesc(a.getId(), PageRequest.of(0, size)))
                .orElse(List.of())
                .stream()
                .map(EmailController::toView)
                .toList();
    }

    private static EmailView toView(Email e) {
        return new EmailView(e.getId(), e.getFromEmail(), e.getFromName(), e.getSubject(), e.getSnippet(),
                e.getReceivedAt(), e.getCategory(), e.getPriority(), e.getPriorityReason(), e.isNeedsAction(),
                e.getSummary(), e.getProcessedAt() != null);
    }
}
