package app.mailtracker.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import java.util.HashMap;
import java.util.Map;

/**
 * Builds the redirect to Google's consent page.
 *
 * <p>Gmail sync runs in the background long after sign-in, so it needs a refresh token, which
 * Google only issues with {@code access_type=offline}. Google returns it the first time a user
 * consents, but not on later sign-ins. So the consent screen is forced ({@code prompt=consent})
 * only when the request asks for it with {@code ?consent=true}. {@link GoogleLoginSuccessHandler}
 * sends the user back here with that flag when no refresh token is stored.
 */
public class GoogleAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

    /** Session flag: this sign-in already forced consent, so don't force it again (no loops). */
    static final String CONSENT_FORCED = GoogleAuthorizationRequestResolver.class.getName() + ".CONSENT_FORCED";
    static final String CONSENT_PARAM = "consent";

    private final DefaultOAuth2AuthorizationRequestResolver delegate;

    public GoogleAuthorizationRequestResolver(ClientRegistrationRepository registrations, String baseUri) {
        this.delegate = new DefaultOAuth2AuthorizationRequestResolver(registrations, baseUri);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        return customize(request, delegate.resolve(request));
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        return customize(request, delegate.resolve(request, clientRegistrationId));
    }

    private OAuth2AuthorizationRequest customize(HttpServletRequest request, OAuth2AuthorizationRequest original) {
        if (original == null) {
            return null;
        }
        Map<String, Object> params = new HashMap<>(original.getAdditionalParameters());
        params.put("access_type", "offline");
        params.put("include_granted_scopes", "true");

        boolean forceConsent = "true".equalsIgnoreCase(request.getParameter(CONSENT_PARAM));
        if (forceConsent) {
            params.put("prompt", "consent");
        }
        request.getSession().setAttribute(CONSENT_FORCED, forceConsent);

        return OAuth2AuthorizationRequest.from(original).additionalParameters(params).build();
    }
}
