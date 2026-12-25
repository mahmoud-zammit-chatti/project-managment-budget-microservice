package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseSubmissionEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID employeeId,
        UUID projectId,
        String title,
        String reason,
        BigDecimal amount,
        UUID correlationId,
        Instant occurredAt
) {
}
