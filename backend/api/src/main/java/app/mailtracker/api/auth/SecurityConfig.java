package app.mailtracker.api.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
public class SecurityConfig {

    /** Spring's own start URL; GET /api/v1/auth/google/start redirects here. */
    static final String AUTHORIZATION_BASE = "/api/v1/oauth2/authorization";
    /** Must match the redirect URI registered in the Google Cloud console. */
    static final String CALLBACK_PATTERN = "/api/v1/auth/*/callback";
    /** Kept the same as in frontend/nginx.conf.template: only the app's own origin. */
    static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'self'; "
            + "form-action 'self'; frame-ancestors 'none'";

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http,
                                    ClientRegistrationRepository registrations,
                                    GoogleLoginSuccessHandler successHandler,
                                    @Value("${mailtracker.frontend-url}") String frontendUrl) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/api/v1/auth/**", AUTHORIZATION_BASE + "/**").permitAll()
                        // Pub/Sub push (week 2) is authenticated by its Google-signed JWT, not a session.
                        .requestMatchers("/api/v1/webhooks/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .requestMatchers("/actuator/**").denyAll()
                        // Everything else is the web app's own files (when FrontendConfig serves
                        // them), which anyone may load: the data behind them is under /api/.
                        .anyRequest().permitAll())
                // The same headers nginx adds, for when the API serves the web app itself.
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                        .referrerPolicy(r -> r.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
                .oauth2Login(login -> login
                        .authorizationEndpoint(a -> a
                                .baseUri(AUTHORIZATION_BASE)
                                .authorizationRequestResolver(
                                        new GoogleAuthorizationRequestResolver(registrations, AUTHORIZATION_BASE)))
                        .redirectionEndpoint(r -> r.baseUri(CALLBACK_PATTERN))
                        .successHandler(successHandler)
                        .failureUrl(frontendUrl + "?login_error"))
                // The SPA calls the API with fetch: answer 401 instead of redirecting to Google.
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
                .csrf(csrf -> csrf
                        // XSRF-TOKEN cookie the React app reads and returns as the X-XSRF-TOKEN header.
                        .spa()
                        .ignoringRequestMatchers("/api/v1/webhooks/**"))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                        // Spring Session (JDBC) names its cookie SESSION, not JSESSIONID.
                        .deleteCookies("SESSION"));
        return http.build();
    }
}
