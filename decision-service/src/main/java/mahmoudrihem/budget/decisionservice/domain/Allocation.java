package mahmoudrihem.budget.decisionservice.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.AssertTrue;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "allocations")
public class Allocation {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;
    @Column(name = "original_request_id", nullable = false, unique = true)
    private UUID originalRequestId;
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;
    @Column(name = "approved_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal approvedAmount;
    @Column(name = "final_spent_amount", precision = 19, scale = 4)
    private BigDecimal finalSpentAmount;
    @Column(name = "amount_spent", nullable = false, precision = 19, scale = 4)
    private BigDecimal amountSpent = BigDecimal.ZERO;
    @Column(nullable = false)
    private Instant deadline;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "expiry_notified_at")
    private Instant expiryNotifiedAt;
    @Column(name = "final_submission_not_before")
    private Instant finalSubmissionNotBefore;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AllocationStatus status;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @AssertTrue(message = "Allocation amounts must use the budget currency's precision")
    @Transient
    public boolean isCurrencyPrecisionValid() {
        if (category == null || category.getBudget() == null) {
            return false;
        }
        String currency = category.getBudget().getCurrency();
        return CurrencyPrecision.isValid(currency, approvedAmount)
                && (finalSpentAmount == null || CurrencyPrecision.isValid(currency, finalSpentAmount));
    }
}