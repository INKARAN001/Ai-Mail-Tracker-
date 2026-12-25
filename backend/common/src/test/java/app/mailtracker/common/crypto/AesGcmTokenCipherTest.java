package app.mailtracker.common.crypto;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmTokenCipherTest {

    private static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Test
    void roundTripsAToken() {
        var cipher = new AesGcmTokenCipher(randomKey());
        String token = "1//0gExampleRefreshToken-abc_123";

        String sealed = cipher.encrypt(token);

        assertThat(sealed).startsWith("v1:").doesNotContain(token);
        assertThat(cipher.decrypt(sealed)).isEqualTo(token);
    }

    @Test
    void acceptsTheSameKeyInStandardOrUrlSafeBase64() {
        byte[] raw = new byte[32];
        java.util.Arrays.fill(raw, (byte) 0xFB); // encodes with + and / in standard base64
        String standard = Base64.getEncoder().encodeToString(raw);
        String urlSafe = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        assertThat(standard).contains("+").contains("/");
        assertThat(urlSafe).contains("-").contains("_");

        String sealed = new AesGcmTokenCipher(standard).encrypt("secret");

        assertThat(new AesGcmTokenCipher(urlSafe).decrypt(sealed)).isEqualTo("secret");
    }

    @Test
    void usesAFreshNonceEachTime() {
        var cipher = new AesGcmTokenCipher(randomKey());
        assertThat(cipher.encrypt("same")).isNotEqualTo(cipher.encrypt("same"));
    }

    @Test
    void rejectsTamperedCiphertext() {
        var cipher = new AesGcmTokenCipher(randomKey());
        String sealed = cipher.encrypt("secret");
        byte[] bytes = Base64.getDecoder().decode(sealed.substring(3));
        bytes[bytes.length - 1] ^= 0x01; // flip one bit of the GCM tag
        String tampered = "v1:" + Base64.getEncoder().encodeToString(bytes);

        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAWrongKey() {
        String sealed = new AesGcmTokenCipher(randomKey()).encrypt("secret");
        var other = new AesGcmTokenCipher(randomKey());

        assertThatThrownBy(() -> other.decrypt(sealed)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAKeyOfTheWrongLength() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new AesGcmTokenCipher(shortKey)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AesGcmTokenCipher("")).isInstanceOf(IllegalArgumentException.class);
    }
}
