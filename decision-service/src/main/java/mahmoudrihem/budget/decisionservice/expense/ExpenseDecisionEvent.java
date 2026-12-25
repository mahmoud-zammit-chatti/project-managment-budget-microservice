package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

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
        BigDecimal approvedAmount,
        Instant deadline,
        UUID correlationId,
        Instant occurredAt
) {
}
