package mahmoudrihembaha.budget.expenseservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;
import mahmoudrihembaha.budget.expenseservice.exception.ExpenseRuleViolation;

@Entity
@Table(name = "expenses")
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @NotBlank
    @Size(max = 100)
    @Column(name = "employee_id", nullable = false, length = 100)
    private String employeeId;

    @Column(name = "project_id")
    private UUID projectId;

    @NotBlank
    @Size(max = 200)
    @Column(nullable = false, length = 200)
    private String title;

    @NotBlank
    @Size(max = 2000)
    @Column(nullable = false, length = 2000)
    private String reason;

    @Column(name = "rejection_reason", columnDefinition = "text")
    private String rejectionReason;

    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    @Digits(integer = 16, fraction = 3)
    @Column(name = "requested_amount", nullable = false, precision = 19, scale = 3)
    private BigDecimal requestedAmount;

    @NotBlank
    @Pattern(regexp = "[A-Z]{3}")
    @Column(nullable = false, length = 3)
    private String currency;

    // A snapshot supplied by Decision Service when an allocation is received.
    @Column(name = "allocation_id")
    private UUID allocationId;

    @DecimalMin("0")
    @Digits(integer = 16, fraction = 3)
    @Column(name = "allocated_amount", precision = 19, scale = 3)
    private BigDecimal allocatedAmount;

    @DecimalMin("0")
    @Digits(integer = 16, fraction = 3)
    @Column(name = "spent_amount", precision = 19, scale = 3)
    private BigDecimal spentAmount = BigDecimal.ZERO;

    @DecimalMin("0")
    @Digits(integer = 16, fraction = 3)
    @Column(name = "final_amount", precision = 19, scale = 3)
    private BigDecimal finalAmount;

    @Column(name = "final_submission_id")
    private UUID finalSubmissionId;

    @Column(name = "allocation_deadline")
    private Instant allocationDeadline;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ExpenseStatus status = ExpenseStatus.PENDING_DECISION;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    protected Expense() {
    }

    public Expense(UUID projectId, String employeeId, String title, String reason,
                   BigDecimal requestedAmount, String currency) {
        this.projectId = java.util.Objects.requireNonNull(projectId, "projectId");
        this.employeeId = employeeId;
        this.title = title;
        this.reason = reason;
        this.requestedAmount = requestedAmount;
        this.currency = currency;
    }

    @PrePersist
    private void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    private void onUpdate() {
        updatedAt = Instant.now();
    }

    public void recordApproval() {
        if (status == ExpenseStatus.PENDING_DECISION) {
            status = ExpenseStatus.APPROVED;
        } else if (status == ExpenseStatus.REJECTED) {
            throw new ExpenseRuleViolation("A rejected expense cannot be approved.");
        }
        // A later lifecycle state already includes the approval.
    }

    public void recordRejection() {
        recordRejection(null);
    }

    public void recordRejection(String reason) {
        if (status == ExpenseStatus.REJECTED) {
            if (rejectionReason == null && reason != null) rejectionReason = reason;
            return;
        }
        if (status != ExpenseStatus.PENDING_DECISION) {
            throw new ExpenseRuleViolation("The expense cannot be rejected in its current state.");
        }
        status = ExpenseStatus.REJECTED;
        rejectionReason = reason;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void recordExpiration(UUID id) {
        requireAllocation(id);
        if (status == ExpenseStatus.ALLOCATED || status == ExpenseStatus.IN_PROGRESS
                || status == ExpenseStatus.FINAL_AMOUNT_REJECTED) {
            status = ExpenseStatus.EXPIRED;
        } else if (status != ExpenseStatus.EXPIRED && status != ExpenseStatus.FINALIZED) {
            throw new ExpenseRuleViolation("The allocation cannot expire in its current state.");
        }
    }

    public void requireAllocation(UUID id) {
        if (id == null || !id.equals(allocationId)) {
            throw new ExpenseRuleViolation("The allocation does not match this expense.");
        }
    }
    public void recordAllocation(UUID id, BigDecimal amount, Instant deadline) {
        if (status != ExpenseStatus.PENDING_DECISION && status != ExpenseStatus.APPROVED) {
            throw new ExpenseRuleViolation("An allocation cannot be applied in the current state.");
        }
        if (id == null || deadline == null || !isValidAmount(amount) || amount.signum() <= 0) {
            throw new ExpenseRuleViolation("Allocation details are invalid.");
        }
        allocationId = id;
        allocatedAmount = amount.setScale(3, RoundingMode.UNNECESSARY);
        allocationDeadline = deadline;
        status = ExpenseStatus.ALLOCATED;
    }

    public void recordAdditionalFunding(UUID id, BigDecimal newApprovedAmount, Instant newDeadline,
                                        UUID invalidatedSubmissionId) {
        requireAllocation(id);
        if (newApprovedAmount == null || newDeadline == null || !isValidAmount(newApprovedAmount)
                || newApprovedAmount.compareTo(allocatedAmount) <= 0) {
            throw new ExpenseRuleViolation("Additional funding details are invalid.");
        }
        if (status == ExpenseStatus.PENDING_FINAL_REVIEW) {
            if (invalidatedSubmissionId == null || !invalidatedSubmissionId.equals(finalSubmissionId)) {
                throw new ExpenseRuleViolation("The additional funding event must identify the invalidated final submission.");
            }
            finalAmount = null;
            finalSubmissionId = null;
            status = spentAmount.signum() > 0 ? ExpenseStatus.IN_PROGRESS : ExpenseStatus.ALLOCATED;
        } else if (invalidatedSubmissionId != null) {
            throw new ExpenseRuleViolation("The event invalidated a final submission that is not pending.");
        } else if (status != ExpenseStatus.ALLOCATED && status != ExpenseStatus.IN_PROGRESS
                && status != ExpenseStatus.FINAL_AMOUNT_REJECTED) {
            throw new ExpenseRuleViolation("Additional funding cannot be applied in the current state.");
        }
        allocatedAmount = newApprovedAmount.setScale(3, RoundingMode.UNNECESSARY);
        allocationDeadline = newDeadline;
    }

    public void updateSpending(BigDecimal amount, Instant now) {
        validateSpending(amount, now);
        spentAmount = amount;
        status = ExpenseStatus.IN_PROGRESS;
    }

    public void submitFinalSpending(BigDecimal amount, UUID submissionId, Instant now) {
        if (submissionId == null) {
            throw new ExpenseRuleViolation("A final submission ID is required.");
        }
        validateSpending(amount, now);
        spentAmount = amount;
        finalAmount = amount;
        finalSubmissionId = submissionId;
        status = ExpenseStatus.PENDING_FINAL_REVIEW;
    }

    public boolean recordFinalAmountApproval(UUID id, UUID submissionId, BigDecimal amount) {
        requireAllocation(id);
        if (!submissionId.equals(finalSubmissionId) || status != ExpenseStatus.PENDING_FINAL_REVIEW) {
            return false;
        }
        if (amount == null || finalAmount == null || amount.compareTo(finalAmount) != 0) {
            throw new ExpenseRuleViolation("The approved amount does not match the pending final submission.");
        }
        finalAmount = amount.setScale(3, RoundingMode.UNNECESSARY);
        spentAmount = amount.setScale(3, RoundingMode.UNNECESSARY);
        status = ExpenseStatus.FINALIZED;
        return true;
    }

    public boolean recordFinalAmountRejection(UUID id, UUID submissionId, BigDecimal amount) {
        requireAllocation(id);
        if (!submissionId.equals(finalSubmissionId) || status != ExpenseStatus.PENDING_FINAL_REVIEW) {
            return false;
        }
        if (amount == null || finalAmount == null || amount.compareTo(finalAmount) != 0) {
            throw new ExpenseRuleViolation("The rejected amount does not match the pending final submission.");
        }
        status = ExpenseStatus.FINAL_AMOUNT_REJECTED;
        return true;
    }

    private void validateSpending(BigDecimal amount, Instant now) {
        if (status != ExpenseStatus.ALLOCATED && status != ExpenseStatus.IN_PROGRESS
                && status != ExpenseStatus.FINAL_AMOUNT_REJECTED) {
            throw new ExpenseRuleViolation("Spending requires an active allocation.");
        }
        if (allocationDeadline == null || !now.isBefore(allocationDeadline)) {
            throw new ExpenseRuleViolation("The allocation deadline has passed.");
        }
        if (!isValidAmount(amount) || allocatedAmount == null || amount.compareTo(allocatedAmount) > 0) {
            throw new ExpenseRuleViolation("Spending must be nonnegative and within the approved allocation.");
        }
    }

    private static boolean isValidAmount(BigDecimal amount) {
        if (amount == null || amount.signum() < 0) {
            return false;
        }
        BigDecimal normalized = amount.stripTrailingZeros();
        return normalized.scale() <= 3 && normalized.precision() - normalized.scale() <= 16;
    }
    public UUID getRequestId() { return requestId; }
    public UUID getProjectId() { return projectId; }
    public String getEmployeeId() { return employeeId; }
    public String getTitle() { return title; }
    public String getReason() { return reason; }
    public BigDecimal getRequestedAmount() { return requestedAmount; }
    public String getCurrency() { return currency; }
    public UUID getAllocationId() { return allocationId; }
    public BigDecimal getAllocatedAmount() { return allocatedAmount; }
    public BigDecimal getSpentAmount() { return spentAmount; }
    public BigDecimal getFinalAmount() { return finalAmount; }
    public UUID getFinalSubmissionId() { return finalSubmissionId; }
    public Instant getAllocationDeadline() { return allocationDeadline; }
    public ExpenseStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}