package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReviewDecisionView(
        String outcome,
        UUID requestId,
        UUID allocationId,
        UUID categoryId,
        BigDecimal approvedAmount,
        Instant deadline,
        String reasonCode
) {
}
