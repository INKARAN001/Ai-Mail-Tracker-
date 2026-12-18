package app.inboxpilot.api.config;

import app.inboxpilot.common.crypto.AesGcmTokenCipher;
import app.inboxpilot.common.crypto.TokenCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CryptoConfig {

    @Bean
    TokenCipher tokenCipher(@Value("${inboxpilot.token-encryption-key}") String key) {
        return new AesGcmTokenCipher(key);
    }
}
