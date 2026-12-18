package app.mailtracker.api.auth;

import app.mailtracker.common.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoogleLoginSuccessHandlerTest {

    private static final String RECONSENT = SecurityConfig.AUTHORIZATION_BASE + "/google?consent=true";

    private final OAuth2AuthorizedClientService clients = mock(OAuth2AuthorizedClientService.class);
    private final AccountLinkService linker = mock(AccountLinkService.class);
    private final GoogleLoginSuccessHandler handler = new GoogleLoginSuccessHandler(clients, linker, "/");

    private final User user = new User("sub-1", "student@example.com", "A Student");
    private OAuth2AuthenticationToken authentication;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        var idToken = OidcIdToken.withTokenValue("id-token")
                .subject("sub-1").claim("email", "student@example.com").claim("name", "A Student")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .build();
        authentication = new OAuth2AuthenticationToken(new DefaultOidcUser(List.of(), idToken), List.of(), "google");
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
    }

    private void googleReturns(String refreshToken) {
        var registration = ClientRegistration.withRegistrationId("google")
                .clientId("c").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/cb").authorizationUri("https://a").tokenUri("https://t")
                .build();
        var access = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access",
                Instant.now(), Instant.now().plusSeconds(3600));
        var refresh = refreshToken == null ? null : new OAuth2RefreshToken(refreshToken, Instant.now());
        when(clients.loadAuthorizedClient("google", "sub-1"))
                .thenReturn(new OAuth2AuthorizedClient(registration, "sub-1", access, refresh));
    }

    @Test
    void savesANewRefreshTokenAndGoesToTheApp() throws Exception {
        googleReturns("1//new-token");
        when(linker.link(eq("sub-1"), any(), any(), eq("1//new-token")))
                .thenReturn(new AccountLinkService.Linked(user, true));

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo("/");
        verify(clients).removeAuthorizedClient("google", "sub-1");
    }

    @Test
    void returningUserWithAStoredTokenIsNotAskedForConsentAgain() throws Exception {
        googleReturns(null);
        when(linker.link(eq("sub-1"), any(), any(), isNull())).thenReturn(new AccountLinkService.Linked(user, true));

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo("/");
    }

    @Test
    void noTokenAnywhereSendsTheUserThroughConsentOnce() throws Exception {
        googleReturns(null);
        when(linker.link(eq("sub-1"), any(), any(), isNull())).thenReturn(new AccountLinkService.Linked(user, false));
        request.getSession().setAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED, false);

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo(RECONSENT);
    }

    @Test
    void emailOwnedByAnotherGoogleAccountSignsTheUserOutWithAClearError() throws Exception {
        googleReturns("1//new-token");
        when(linker.link(eq("sub-1"), any(), any(), any())).thenThrow(new AccountLinkService.EmailInUseException());
        var session = request.getSession();

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo("/?login_error=email_in_use");
        assertThat(((org.springframework.mock.web.MockHttpSession) session).isInvalid()).isTrue();
        verify(clients).removeAuthorizedClient("google", "sub-1");
    }

    @Test
    void stillNoTokenAfterForcedConsentStopsInsteadOfLooping() throws Exception {
        googleReturns(null);
        when(linker.link(eq("sub-1"), any(), any(), isNull())).thenReturn(new AccountLinkService.Linked(user, false));
        request.getSession().setAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED, true);

        handler.onAuthenticationSuccess(request, response, authentication);

        assertThat(response.getRedirectedUrl()).isEqualTo("/");
        assertThat(request.getSession().getAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED)).isNull();
    }
}
