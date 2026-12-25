package app.mailtracker.worker.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Settings under {@code mailtracker.*} in application.yml. */
@ConfigurationProperties("mailtracker")
public record WorkerProperties(String tokenEncryptionKey, Google google, Sync sync, Ai ai) {

    /** OAuth client (the same one the API signs in with) and the Google endpoints. */
    public record Google(String clientId, String clientSecret, String tokenUri, String gmailApiUrl) {}

    /**
     * @param interval           pause between the end of one sync round and the start of the next
     * @param initialDays        how far back the first sync of a new account reads
     * @param maxInitialMessages upper bound for that first sync, so a huge inbox cannot stall the worker
     */
    public record Sync(boolean enabled, Duration interval, int initialDays, int maxInitialMessages) {}

    /**
     * @param apiKey        Anthropic API key; when blank, AI sorting is off and only the fixed rules run
     * @param batchSize     emails sorted per account per run
     * @param maxInputChars how much of the cleaned email text the model reads (the plan says 2,000)
     */
    public record Ai(boolean enabled, String apiKey, String model, int batchSize, int maxInputChars) {}
}
