package mahmoudrihembaha.budget.expenseservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@Schema(description = "Montant cumulé déclaré dans la devise de l’allocation")
public record SpendingRequest(
    @Schema(description = "Montant positif ou nul, au plus trois décimales, limité à l’allocation", example = "600.000")
    @NotNull @DecimalMin("0") @Digits(integer = 16, fraction = 3) BigDecimal amount
) {}
