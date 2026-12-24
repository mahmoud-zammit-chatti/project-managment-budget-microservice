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
import java.time.Instant;
import java.util.UUID;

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

    @NotBlank
    @Size(max = 200)
    @Column(nullable = false, length = 200)
    private String title;

    @NotBlank
    @Size(max = 2000)
    @Column(nullable = false, length = 2000)
    private String reason;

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

    public Expense(String employeeId, String title, String reason,
                   BigDecimal requestedAmount, String currency) {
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

    public UUID getRequestId() { return requestId; }
    public String getEmployeeId() { return employeeId; }
    public String getTitle() { return title; }
    public String getReason() { return reason; }
    public BigDecimal getRequestedAmount() { return requestedAmount; }
    public String getCurrency() { return currency; }
    public UUID getAllocationId() { return allocationId; }
    public BigDecimal getAllocatedAmount() { return allocatedAmount; }
    public BigDecimal getSpentAmount() { return spentAmount; }
    public BigDecimal getFinalAmount() { return finalAmount; }
    public Instant getAllocationDeadline() { return allocationDeadline; }
    public ExpenseStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
