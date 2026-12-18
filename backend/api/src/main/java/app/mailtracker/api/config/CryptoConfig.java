package app.mailtracker.api.config;

import app.mailtracker.common.crypto.AesGcmTokenCipher;
import app.mailtracker.common.crypto.TokenCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CryptoConfig {

    @Bean
    TokenCipher tokenCipher(@Value("${mailtracker.token-encryption-key}") String key) {
        return new AesGcmTokenCipher(key);
    }
}
