package app.mailtracker.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The free Render setup: the API serves the built web app itself (WEB_STATIC_DIR). */
@SpringBootTest(properties = {
        "GOOGLE_CLIENT_ID=test-client",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "TOKEN_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class FrontendIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void webApp(DynamicPropertyRegistry registry) throws IOException {
        Path dir = Files.createTempDirectory("web");
        Files.writeString(dir.resolve("index.html"), "<html>the app</html>");
        Files.createDirectories(dir.resolve("assets"));
        Files.writeString(dir.resolve("assets/index-abc123.js"), "console.log('app')");
        Files.writeString(dir.getParent().resolve("secret.txt"), "outside the web folder");
        registry.add("WEB_STATIC_DIR", dir::toString);
    }

    @Autowired MockMvc mvc;

    @Test
    void theAppLoadsWithoutSigningInWithTheSecurityHeaders() throws Exception {
        // "/" is forwarded to index.html (MockMvc records the forward but does not follow it).
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"));
    }

    @Test
    void theAppsOwnPagesGetTheAppSoAReloadWorks() throws Exception {
        mvc.perform(get("/index.html")).andExpect(status().isOk()).andExpect(content().string("<html>the app</html>"));
        mvc.perform(get("/board")).andExpect(status().isOk()).andExpect(content().string("<html>the app</html>"));
        mvc.perform(get("/settings/notifications")).andExpect(content().string("<html>the app</html>"));
    }

    @Test
    void hashedFilesAreCachedForAYear() throws Exception {
        mvc.perform(get("/assets/index-abc123.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=31536000")));
    }

    @Test
    void missingFilesUnknownApiPathsAndOtherFoldersAreNotTheApp() throws Exception {
        mvc.perform(get("/assets/missing.js")).andExpect(status().isNotFound());
        mvc.perform(get("/favicon.ico")).andExpect(status().isNotFound());
        mvc.perform(get("/../secret.txt")).andExpect(status().is4xxClientError());
        mvc.perform(get("/%2e%2e/secret.txt")).andExpect(status().is4xxClientError());
    }

    @Test
    void theApiStillNeedsASessionAndActuatorShowsOnlyHealth() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/no-such-thing")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
