package app.mailtracker.api.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GoogleAuthorizationRequestResolverTest {

    private final GoogleAuthorizationRequestResolver resolver = new GoogleAuthorizationRequestResolver(
            new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                    .clientId("client").clientSecret("secret")
                    .redirectUri("{baseUrl}/api/v1/auth/{registrationId}/callback")
                    .scope("openid", "email", "https://www.googleapis.com/auth/gmail.modify")
                    .build()),
            SecurityConfig.AUTHORIZATION_BASE);

    private static MockHttpServletRequest start() {
        var request = new MockHttpServletRequest("GET", SecurityConfig.AUTHORIZATION_BASE + "/google");
        request.setServletPath(SecurityConfig.AUTHORIZATION_BASE + "/google");
        return request;
    }

    @Test
    void normalSignInAsksForOfflineAccessWithoutForcingConsent() {
        MockHttpServletRequest request = start();

        OAuth2AuthorizationRequest auth = resolver.resolve(request);

        assertThat(auth).isNotNull();
        assertThat(auth.getAdditionalParameters())
                .containsEntry("access_type", "offline")
                .doesNotContainKey("prompt");
        assertThat(auth.getRedirectUri()).endsWith("/api/v1/auth/google/callback");
        assertThat(request.getSession().getAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED)).isEqualTo(false);
    }

    @Test
    void consentFlagForcesTheConsentScreenAndIsRememberedInTheSession() {
        MockHttpServletRequest request = start();
        request.setParameter("consent", "true");

        OAuth2AuthorizationRequest auth = resolver.resolve(request);

        assertThat(auth.getAdditionalParameters())
                .containsEntry("access_type", "offline")
                .containsEntry("prompt", "consent");
        assertThat(auth.getAuthorizationRequestUri()).contains("prompt=consent");
        assertThat(request.getSession().getAttribute(GoogleAuthorizationRequestResolver.CONSENT_FORCED)).isEqualTo(true);
    }

    @Test
    void otherPathsAreNotAuthorizationRequests() {
        var request = new MockHttpServletRequest("GET", "/api/v1/me");
        request.setServletPath("/api/v1/me");
        assertThat(resolver.resolve(request)).isNull();
    }
}
