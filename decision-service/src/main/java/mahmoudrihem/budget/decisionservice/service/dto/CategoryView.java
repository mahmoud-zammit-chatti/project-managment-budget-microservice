package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CategoryView(
        UUID id,
        UUID budgetId,
        UUID projectId,
        String currency,
        String name,
        BigDecimal limitAmount,
        boolean archived,
        Instant createdAt,
        Instant updatedAt
) {
}
