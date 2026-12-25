package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.outbox.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxEventTests {

    @Test
    void defersLocallyRejectedCallsWithoutUsingDeliveryAttempts() {
        Instant now = Instant.now();
        var event = new ExpenseEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            null, EventType.EXPENSE_CREATED, BigDecimal.TEN, "TND", now, "employee");
        var outbox = new OutboxEvent(event, "{}");
        outbox.acknowledge(Destination.KAFKA);
        outbox.defer(Destination.AUDIT, now.plusSeconds(5), "Circuit open");
        assertThat(outbox.getAuditAttempts()).isZero();
        assertThat(outbox.isDue(Destination.AUDIT, now)).isFalse();
        assertThat(outbox.isDue(Destination.AUDIT, now.plusSeconds(5))).isTrue();
        assertThat(outbox.getKafkaStatus()).isEqualTo(DeliveryStatus.DELIVERED);
    }
    @Test
    void tracksDestinationsAndReplaysOnlyFailedDelivery() {
        Instant now = Instant.now();
        var event = new ExpenseEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            null, EventType.EXPENSE_CREATED, BigDecimal.TEN, "TND", now, "emp-1");
        var outbox = new OutboxEvent(event, "{}");
        outbox.acknowledge(Destination.KAFKA);
        outbox.recordFailure(Destination.AUDIT, now, 1, "Unavailable");

        assertThat(outbox.getKafkaStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(outbox.getAuditStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(outbox.isFullyDelivered()).isFalse();

        outbox.resetFailed(Destination.AUDIT, now);
        assertThat(outbox.isDue(Destination.KAFKA, now)).isFalse();
        assertThat(outbox.isDue(Destination.AUDIT, now)).isTrue();
        outbox.acknowledge(Destination.AUDIT);
        assertThat(outbox.isFullyDelivered()).isTrue();
    }
}

