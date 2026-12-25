package mahmoudrihembaha.budget.expenseservice.outbox;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseEvent(
    UUID eventId, UUID requestId, UUID projectId, UUID allocationId,
    EventType eventType, BigDecimal amount, String currency, Instant timestamp, String actorId,
    String employeeId, String title, String reason, BigDecimal requestedAmount,
    UUID correlationId, int schemaVersion
) {
    public ExpenseEvent(UUID eventId, UUID requestId, UUID projectId, UUID allocationId,
                        EventType eventType, BigDecimal amount, String currency, Instant timestamp, String actorId) {
        this(eventId, requestId, projectId, allocationId, eventType, amount, currency, timestamp,
            actorId, null, null, null, null, requestId, 1);
    }
}
