package app.mailtracker.api.auth;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    /**
     * GET /api/v1/auth/google/start: the plan's public entry point to Google consent.
     * {@code ?consent=true} forces Google's permission screen (used by "Reconnect Gmail").
     */
    @GetMapping("/google/start")
    public ResponseEntity<Void> startGoogle(@RequestParam(defaultValue = "false") boolean consent) {
        String target = SecurityConfig.AUTHORIZATION_BASE + "/google"
                + (consent ? "?" + GoogleAuthorizationRequestResolver.CONSENT_PARAM + "=true" : "");
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, target).build();
    }
}
