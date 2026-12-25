package mahmoudrihem.budget.decisionservice.service.dto;

import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdditionalFundingDecisionView(
        String outcome,
        UUID fundingRequestId,
        UUID requestId,
        UUID allocationId,
        BigDecimal additionalAmount,
        BigDecimal approvedAmount,
        Instant deadline,
        AllocationStatus allocationStatus,
        String reasonCode,
        UUID invalidatedFinalSubmissionId
) {
}
