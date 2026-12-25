package mahmoudrihembaha.budget.expenseservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

@Schema(description = "Demande soumise par un employé pour un projet")
public record CreateExpenseRequest(
    @Schema(description = "UUID du projet concerné", example = "33333333-3333-3333-3333-333333333333")
    @NotNull UUID projectId,
    @Schema(description = "Identifiant de l’employé", example = "emp-a")
    @NotBlank @Size(max = 100) String employeeId,
    @Schema(description = "Titre de la demande", example = "Formation")
    @NotBlank @Size(max = 200) String title,
    @Schema(description = "Justification de la dépense", example = "Participation à une conférence")
    @NotBlank @Size(max = 2000) String reason,
    @Schema(description = "Montant demandé, strictement positif, au plus trois décimales", example = "1000.000")
    @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 16, fraction = 3)
    BigDecimal requestedAmount,
    @Schema(description = "Code de devise en trois lettres majuscules", example = "TND")
    @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency
) {}
