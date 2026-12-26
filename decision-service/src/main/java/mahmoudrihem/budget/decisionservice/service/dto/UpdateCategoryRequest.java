package mahmoudrihem.budget.decisionservice.service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpdateCategoryRequest(
        @NotBlank @Size(max = 255) String name,
        @NotNull BigDecimal limitAmount
) {
}
