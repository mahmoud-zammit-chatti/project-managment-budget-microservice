package mahmoudrihembaha.budget.expenseservice.kafka;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DecisionEvent(
    UUID eventId, String eventType, int eventVersion, UUID requestId, UUID employeeId, UUID projectId,
    String outcome, String reasonCode, String reason, UUID categoryId, UUID allocationId, UUID submissionId,
    BigDecimal approvedAmount, BigDecimal amountSpent, BigDecimal finalAmount, BigDecimal releasedAmount,
    String allocationStatus, String currency, Instant deadline, UUID correlationId, Instant occurredAt,
    String actorId, UUID fundingRequestId, BigDecimal additionalAmount, UUID invalidatedFinalSubmissionId
) {
    public DecisionEvent(UUID eventId, String eventType, int eventVersion, UUID requestId, UUID employeeId,
                         UUID projectId, String outcome, String reasonCode, String reason, UUID categoryId,
                         UUID allocationId, UUID submissionId, BigDecimal approvedAmount, BigDecimal amountSpent,
                         BigDecimal finalAmount, BigDecimal releasedAmount, String allocationStatus, String currency,
                         Instant deadline, UUID correlationId, Instant occurredAt, String actorId) {
        this(eventId, eventType, eventVersion, requestId, employeeId, projectId, outcome, reasonCode, reason,
            categoryId, allocationId, submissionId, approvedAmount, amountSpent, finalAmount, releasedAmount,
            allocationStatus, currency, deadline, correlationId, occurredAt, actorId, null, null, null);
    }
    public DecisionEvent(UUID eventId, UUID requestId, UUID projectId, EventType eventType,
                         UUID allocationId, BigDecimal amount, String currency, Instant deadline,
                         Instant timestamp, String actorId) {
        this(eventId, eventType.wireType(), 1, requestId, null, projectId, null, null, null, null,
            allocationId, null, amount, null, null, null, null, currency, deadline, requestId,
            timestamp, actorId, null, null, null);
    }
}