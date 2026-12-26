package mahmoudrihembaha.budget.expenseservice.outbox;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseEvent(
    UUID eventId, UUID requestId, UUID projectId, UUID allocationId,
    EventType eventType, BigDecimal amount, String currency,
    @JsonProperty("occurredAt") @JsonAlias("timestamp") Instant timestamp, String actorId,
    String employeeId, String title, String reason, BigDecimal requestedAmount,
    UUID correlationId,
    @JsonProperty("eventVersion") @JsonAlias("schemaVersion") int schemaVersion,
    UUID submissionId
) {
    public ExpenseEvent(UUID eventId, UUID requestId, UUID projectId, UUID allocationId,
                        EventType eventType, BigDecimal amount, String currency, Instant timestamp, String actorId,
                        String employeeId, String title, String reason, BigDecimal requestedAmount,
                        UUID correlationId, int schemaVersion) {
        this(eventId, requestId, projectId, allocationId, eventType, amount, currency, timestamp,
            actorId, employeeId, title, reason, requestedAmount, correlationId, schemaVersion, null);
    }

    public ExpenseEvent(UUID eventId, UUID requestId, UUID projectId, UUID allocationId,
                        EventType eventType, BigDecimal amount, String currency, Instant timestamp, String actorId) {
        this(eventId, requestId, projectId, allocationId, eventType, amount, currency, timestamp,
            actorId, null, null, null, null, requestId, 1, null);
    }
}
