package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdditionalFundingReviewView(
        UUID reviewId,
        UUID fundingRequestId,
        UUID requestId,
        UUID allocationId,
        UUID employeeId,
        UUID projectId,
        UUID categoryId,
        String categoryName,
        BigDecimal approvedAmount,
        BigDecimal amountSpent,
        BigDecimal requestedIncrease,
        String currency,
        Instant deadline,
        Instant submittedAt
) {
}
