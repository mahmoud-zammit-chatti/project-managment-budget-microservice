package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AllocationLifecycleEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID submissionId,
        UUID allocationId,
        UUID employeeId,
        UUID projectId,
        String currency,
        String outcome,
        String reasonCode,
        String reason,
        BigDecimal approvedAmount,
        BigDecimal amountSpent,
        BigDecimal finalAmount,
        BigDecimal releasedAmount,
        String allocationStatus,
        Instant deadline,
        UUID correlationId,
        Instant occurredAt,
        String actorId
) {
}