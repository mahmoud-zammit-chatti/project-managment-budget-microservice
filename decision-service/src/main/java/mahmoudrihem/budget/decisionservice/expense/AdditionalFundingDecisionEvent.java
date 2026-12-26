package mahmoudrihem.budget.decisionservice.expense;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdditionalFundingDecisionEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID fundingRequestId,
        UUID allocationId,
        UUID employeeId,
        UUID projectId,
        String outcome,
        String reasonCode,
        String reason,
        BigDecimal additionalAmount,
        BigDecimal approvedAmount,
        String currency,
        String status,
        Instant deadline,
        UUID invalidatedFinalSubmissionId,
        UUID correlationId,
        Instant occurredAt
) {
}
