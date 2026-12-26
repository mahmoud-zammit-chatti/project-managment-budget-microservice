package mahmoudrihem.budget.decisionservice.service.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ReactivateCategoryRequest(@NotNull BigDecimal newAvailableAmount) {
}
