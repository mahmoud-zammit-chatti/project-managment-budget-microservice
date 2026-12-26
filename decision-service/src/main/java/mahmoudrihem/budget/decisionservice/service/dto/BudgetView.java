package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record BudgetView(
        UUID id,
        UUID projectId,
        String currency,
        BigDecimal totalAmount,
        Instant createdAt,
        Instant updatedAt
) {
}