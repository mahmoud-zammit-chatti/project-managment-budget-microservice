package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record FinalSpendingReviewView(
        UUID reviewId,
        UUID submissionId,
        UUID requestId,
        UUID allocationId,
        UUID employeeId,
        UUID projectId,
        UUID categoryId,
        String categoryName,
        BigDecimal approvedAmount,
        BigDecimal amountSpent,
        BigDecimal requestedFinalAmount,
        String currency,
        Instant deadline,
        Instant submittedAt
) {
}
