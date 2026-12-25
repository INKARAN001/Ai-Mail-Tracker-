package app.mailtracker.worker.ai;

/**
 * Sorts one email with an AI model. One interface, so the provider can be swapped by changing
 * one class (see docs/decisions/0001-llm-provider.md).
 */
public interface EmailClassifier {

    sealed interface Result permits Sorted, Unsorted {}

    record Sorted(Classification classification) implements Result {}

    /** The model could not sort this email and asking again will not help (for example a refusal). */
    record Unsorted(String reason) implements Result {}

    /** False when no API key is configured: emails then wait until one is. */
    boolean enabled();

    /**
     * @throws RuntimeException for failures worth retrying later: network, rate limit, outage,
     *                          or a request the API rejected
     */
    Result classify(EmailInput email);

    EmailClassifier DISABLED = new EmailClassifier() {
        @Override
        public boolean enabled() {
            return false;
        }

        @Override
        public Result classify(EmailInput email) {
            throw new IllegalStateException("AI sorting is turned off");
        }
    };
}
