package mahmoudrihem.budget.decisionservice.expense;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ExpenseSubmissionEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID employeeId,
        UUID projectId,
        String title,
        String reason,
        BigDecimal amount,
        String currency,
        UUID correlationId,
        Instant occurredAt
) {
}
