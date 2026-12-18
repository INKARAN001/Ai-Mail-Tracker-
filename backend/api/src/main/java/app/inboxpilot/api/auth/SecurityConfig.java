package app.inboxpilot.api.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
public class SecurityConfig {

    /** Spring's own start URL; GET /api/v1/auth/google/start redirects here. */
    static final String AUTHORIZATION_BASE = "/api/v1/oauth2/authorization";
    /** Must match the redirect URI registered in the Google Cloud console. */
    static final String CALLBACK_PATTERN = "/api/v1/auth/*/callback";

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http,
                                    ClientRegistrationRepository registrations,
                                    GoogleLoginSuccessHandler successHandler,
                                    @Value("${inboxpilot.frontend-url}") String frontendUrl) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/api/v1/auth/**", AUTHORIZATION_BASE + "/**").permitAll()
                        // Pub/Sub push (week 2) is authenticated by its Google-signed JWT, not a session.
                        .requestMatchers("/api/v1/webhooks/**").permitAll()
                        .anyRequest().authenticated())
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
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                        .ignoringRequestMatchers("/api/v1/webhooks/**"))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                        // Spring Session (JDBC) names its cookie SESSION, not JSESSIONID.
                        .deleteCookies("SESSION"));
        return http.build();
    }
}
