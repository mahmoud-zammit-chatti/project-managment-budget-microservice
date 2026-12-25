package mahmoudrihembaha.budget.expenseservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record SpendingRequest(
    @NotNull @DecimalMin("0") @Digits(integer = 16, fraction = 3) BigDecimal amount
) {}
