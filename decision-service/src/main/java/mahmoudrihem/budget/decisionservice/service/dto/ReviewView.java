package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReviewView(
        UUID id,
        UUID requestId,
        UUID employeeId,
        UUID projectId,
        UUID budgetId,
        String title,
        String reason,
        BigDecimal requestedAmount,
        String currency,
        UUID suggestedCategoryId,
        String suggestedCategoryName,
        Double suggestionConfidence,
        String suggestionModelVersion,
        String suggestionExplanation,
        Instant createdAt
) {
}
