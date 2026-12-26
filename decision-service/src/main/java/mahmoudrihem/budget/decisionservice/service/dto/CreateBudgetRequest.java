package mahmoudrihem.budget.decisionservice.service.dto;

import java.math.BigDecimal;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateBudgetRequest(
        @NotNull UUID projectId,
        @NotBlank String currency,
        @NotNull @Positive BigDecimal totalAmount
) {
}