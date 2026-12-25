package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseAdditionalFundingRequestedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID fundingRequestId,
        UUID allocationId,
        UUID employeeId,
        BigDecimal additionalAmount,
        UUID correlationId,
        Instant occurredAt
) {
}
