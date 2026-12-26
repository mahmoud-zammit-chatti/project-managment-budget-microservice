package mahmoudrihem.budget.decisionservice.expense;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ExpenseFinalAmountSubmittedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID requestId,
        UUID submissionId,
        UUID allocationId,
        UUID employeeId,
        @JsonAlias("amount") BigDecimal finalAmount,
        String currency,
        UUID correlationId,
        Instant occurredAt
) {
}
