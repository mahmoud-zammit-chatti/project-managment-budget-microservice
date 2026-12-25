package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseFinalAmountSubmittedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID submissionId,
        UUID allocationId,
        UUID employeeId,
        BigDecimal finalAmount,
        UUID correlationId,
        Instant occurredAt
) {
}
