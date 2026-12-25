package app.mailtracker.worker.config;

import app.mailtracker.common.crypto.AesGcmTokenCipher;
import app.mailtracker.common.crypto.TokenCipher;
import app.mailtracker.worker.ai.ClaudeEmailClassifier;
import app.mailtracker.worker.ai.EmailClassifier;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

@Configuration
@EnableConfigurationProperties(WorkerProperties.class)
public class WorkerConfig {

    private static final Logger log = LoggerFactory.getLogger(WorkerConfig.class);

    @Bean
    TokenCipher tokenCipher(WorkerProperties props) {
        return new AesGcmTokenCipher(props.tokenEncryptionKey());
    }

    /** Shared HTTP settings for calls to Google. Each client copies it with clone(). */
    @Bean
    RestClient.Builder googleRestClientBuilder() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(30));
        return RestClient.builder().requestFactory(factory);
    }

    /** Claude when an API key is set; otherwise a stand-in that keeps AI sorting off. */
    @Bean
    EmailClassifier emailClassifier(WorkerProperties props) {
        WorkerProperties.Ai ai = props.ai();
        if (!ai.enabled() || ai.apiKey() == null || ai.apiKey().isBlank()) {
            log.warn("AI sorting is off: set ANTHROPIC_API_KEY to turn it on. The fixed rules still run.");
            return EmailClassifier.DISABLED;
        }
        return new ClaudeEmailClassifier(
                AnthropicOkHttpClient.builder().apiKey(ai.apiKey()).timeout(Duration.ofSeconds(60)).build(),
                ai.model());
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
