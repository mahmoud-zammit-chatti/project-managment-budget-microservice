package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseSpendingUpdateEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID allocationId,
        UUID employeeId,
        BigDecimal amountSpent,
        UUID correlationId,
        Instant occurredAt
) {
}
