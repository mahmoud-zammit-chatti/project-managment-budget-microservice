package mahmoudrihem.budget.decisionservice.outbox;

import java.time.Instant;

public final class OutboxRetryBackoff {
    private OutboxRetryBackoff() {
    }

    public static Instant nextAttemptAt(int attempts, Instant attemptedAt, long initialDelayMillis, long maxDelayMillis) {
        if (attempts < 1 || initialDelayMillis <= 0 || maxDelayMillis < initialDelayMillis) {
            throw new IllegalArgumentException("Invalid outbox retry backoff settings");
        }

        long delayMillis = initialDelayMillis;
        for (int attempt = 1; attempt < attempts && delayMillis < maxDelayMillis; attempt++) {
            delayMillis = delayMillis > maxDelayMillis / 2 ? maxDelayMillis : Math.min(maxDelayMillis, delayMillis * 2);
        }
        return attemptedAt.plusMillis(delayMillis);
    }
}
