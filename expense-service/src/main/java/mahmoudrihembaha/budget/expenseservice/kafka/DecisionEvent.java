package mahmoudrihembaha.budget.expenseservice.kafka;

import mahmoudrihembaha.budget.expenseservice.outbox.EventType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record DecisionEvent(
    UUID eventId, UUID requestId, UUID projectId, EventType eventType,
    UUID allocationId, BigDecimal amount, String currency, Instant deadline,
    Instant timestamp, String actorId
) {}
