package mahmoudrihembaha.budget.expenseservice.dto;

import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExpenseResponse(
    UUID requestId, UUID projectId, String employeeId, String title, String reason,
    BigDecimal requestedAmount, String currency, UUID allocationId,
    BigDecimal allocatedAmount, BigDecimal spentAmount, BigDecimal finalAmount, UUID finalSubmissionId,
    Instant allocationDeadline, ExpenseStatus status, String rejectionReason, Instant createdAt,
    Instant updatedAt, Long version
) {
    public static ExpenseResponse from(Expense expense) {
        return new ExpenseResponse(
            expense.getRequestId(), expense.getProjectId(), expense.getEmployeeId(), expense.getTitle(), expense.getReason(),
            expense.getRequestedAmount(), expense.getCurrency(), expense.getAllocationId(),
            expense.getAllocatedAmount(), expense.getSpentAmount(), expense.getFinalAmount(), expense.getFinalSubmissionId(),
            expense.getAllocationDeadline(), expense.getStatus(), expense.getRejectionReason(), expense.getCreatedAt(),
            expense.getUpdatedAt(), expense.getVersion()
        );
    }
}
