package mahmoudrihem.budget.decisionservice.expense;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ExpenseDecisionEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID employeeId,
        UUID projectId,
        String outcome,
        String reasonCode,
        String reason,
        UUID categoryId,
        UUID allocationId,
        BigDecimal approvedAmount,
        String currency,
        Instant deadline,
        UUID correlationId,
        Instant occurredAt,
        String actorId
) {
}