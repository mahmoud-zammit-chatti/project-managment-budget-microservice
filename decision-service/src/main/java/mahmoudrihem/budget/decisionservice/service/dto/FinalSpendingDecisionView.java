package mahmoudrihem.budget.decisionservice.service.dto;

import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record FinalSpendingDecisionView(
        String outcome,
        UUID requestId,
        UUID allocationId,
        BigDecimal finalSpentAmount,
        BigDecimal releasedAmount,
        AllocationStatus allocationStatus,
        Instant completedAt,
        String reasonCode
) {
}
