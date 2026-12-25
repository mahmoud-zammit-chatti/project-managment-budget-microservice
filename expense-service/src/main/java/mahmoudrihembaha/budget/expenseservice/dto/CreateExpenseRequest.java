package mahmoudrihembaha.budget.expenseservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateExpenseRequest(
    @NotNull UUID projectId,
    @NotBlank @Size(max = 100) String employeeId,
    @NotBlank @Size(max = 200) String title,
    @NotBlank @Size(max = 2000) String reason,
    @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 16, fraction = 3)
    BigDecimal requestedAmount,
    @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency
) {}

