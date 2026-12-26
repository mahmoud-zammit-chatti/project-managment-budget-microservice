package mahmoudrihem.budget.decisionservice;

import mahmoudrihem.budget.decisionservice.outbox.OutboxRetryBackoff;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OutboxRetryBackoffTests {
    @Test
    void increasesDelayExponentiallyAndCapsIt() {
        Instant attemptedAt = Instant.parse("2026-12-25T19:00:00Z");

        assertEquals(attemptedAt.plusSeconds(1), OutboxRetryBackoff.nextAttemptAt(1, attemptedAt, 1000, 4000));
        assertEquals(attemptedAt.plusSeconds(2), OutboxRetryBackoff.nextAttemptAt(2, attemptedAt, 1000, 4000));
        assertEquals(attemptedAt.plusSeconds(4), OutboxRetryBackoff.nextAttemptAt(3, attemptedAt, 1000, 4000));
        assertEquals(attemptedAt.plusSeconds(4), OutboxRetryBackoff.nextAttemptAt(20, attemptedAt, 1000, 4000));
    }

    @Test
    void rejectsInvalidBackoffInputs() {
        assertThrows(IllegalArgumentException.class,
                () -> OutboxRetryBackoff.nextAttemptAt(0, Instant.now(), 1000, 4000));
        assertThrows(IllegalArgumentException.class,
                () -> OutboxRetryBackoff.nextAttemptAt(1, Instant.now(), 0, 4000));
        assertThrows(IllegalArgumentException.class,
                () -> OutboxRetryBackoff.nextAttemptAt(1, Instant.now(), 2000, 1000));
    }
}
