package app.mailtracker.api.web;

import app.mailtracker.common.domain.User;
import app.mailtracker.common.repo.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/** Finds the signed-in user's row, or answers 401 when it no longer exists. */
@Component
public class CurrentUser {

    private final UserRepository users;

    public CurrentUser(UserRepository users) {
        this.users = users;
    }

    public User require(OidcUser principal) {
        return users.findByGoogleSubject(principal.getSubject())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Sign in again"));
    }
}
