package app.mailtracker.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Runs once Google has signed the user in: saves the encrypted refresh token, then drops
 * Spring's in-memory copy of the tokens so they live only (encrypted) in the database.
 *
 * <p>If Google sent no refresh token and none is stored (for example after the database was
 * reset), the user goes through consent once more with prompt=consent, which makes Google
 * issue a new one. That retry happens at most once per sign-in.
 */
@Component
public class GoogleLoginSuccessHandler implements AuthenticationSuccessHandler {

    private final OAuth2AuthorizedClientService clients;
    private final AccountLinkService linker;
    private final String frontendUrl;

    public GoogleLoginSuccessHandler(OAuth2AuthorizedClientService clients,
                                     AccountLinkService linker,
                                     @Value("${mailtracker.frontend-url}") String frontendUrl) {
        this.clients = clients;
        this.linker = linker;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        var token = (OAuth2AuthenticationToken) authentication;
        var oidc = (OidcUser) token.getPrincipal();
        String registrationId = token.getAuthorizedClientRegistrationId();

        OAuth2AuthorizedClient client = clients.loadAuthorizedClient(registrationId, token.getName());
        OAuth2RefreshToken refresh = client == null ? null : client.getRefreshToken();

        AccountLinkService.Linked linked;
        try {
            linked = linker.link(oidc.getSubject(), oidc.getEmail(), oidc.getFullName(),
                    refresh == null ? null : refresh.getTokenValue());
        } catch (AccountLinkService.EmailInUseException e) {
            // Spring has already signed the user in by now: undo that before refusing.
            clients.removeAuthorizedClient(registrationId, token.getName());
            new SecurityContextLogoutHandler().logout(request, response, authentication);
            response.sendRedirect(frontendUrl + "?login_error=email_in_use");
            return;
        }

        clients.removeAuthorizedClient(registrationId, token.getName());

        if (!linked.hasRefreshToken() && !consentAlreadyForced(request)) {
            response.sendRedirect(request.getContextPath() + SecurityConfig.AUTHORIZATION_BASE + "/"
                    + registrationId + "?" + GoogleAuthorizationRequestResolver.CONSENT_PARAM + "=true");
            return;
        }
        response.sendRedirect(frontendUrl);
    }

    private static boolean consentAlreadyForced(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return false;
        }
        Object forced = session.getAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED);
        session.removeAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED);
        return Boolean.TRUE.equals(forced);
    }
}
