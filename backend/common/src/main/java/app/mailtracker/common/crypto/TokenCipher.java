package app.mailtracker.common.crypto;

/**
 * Encrypts Gmail refresh tokens before they are stored.
 * Local and staging use {@link AesGcmTokenCipher}; production swaps in a Cloud KMS
 * implementation (week 7) without touching callers.
 */
public interface TokenCipher {

    String encrypt(String plaintext);

    String decrypt(String ciphertext);
}
