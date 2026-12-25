package app.mailtracker.api.attention;

import app.mailtracker.api.web.ApiException;
import app.mailtracker.api.web.CurrentUser;
import app.mailtracker.common.attention.Attention;
import app.mailtracker.common.domain.Deadline;
import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.DeadlineRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The "Needs attention" panel, and marking a deadline done. */
@RestController
public class AttentionController {

    public record DeadlineUpdate(@NotNull Boolean done) {}

    private final CurrentUser currentUser;
    private final Attention attention;
    private final DeadlineRepository deadlines;

    public AttentionController(CurrentUser currentUser, Attention attention, DeadlineRepository deadlines) {
        this.currentUser = currentUser;
        this.attention = attention;
        this.deadlines = deadlines;
    }

    /** GET /api/v1/attention: deadlines in the next two days, bounces, and 14 days of silence. */
    @GetMapping("/api/v1/attention")
    public List<Attention.Item> list(@AuthenticationPrincipal OidcUser principal) {
        return attention.forUser(currentUser.require(principal).getId(), Instant.now());
    }

    /** PATCH /api/v1/deadlines/{id} with {"done": true}. A done deadline can't be reopened yet. */
    @PatchMapping("/api/v1/deadlines/{id}")
    @Transactional
    public void update(@AuthenticationPrincipal OidcUser principal, @PathVariable UUID id,
                       @Valid @RequestBody DeadlineUpdate body) {
        User user = currentUser.require(principal);
        Deadline deadline = deadlines.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such deadline"));
        if (body.done()) {
            deadline.markDone();
        } else {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "done can only be set to true");
        }
    }
}
