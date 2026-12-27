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
@Table(name = "reviews")
public class Review {
    @Id
    private UUID id;
    @Column(name = "request_id", nullable = false, unique = true)
    private UUID requestId;
    @Column(name = "original_request_id", nullable = false)
    private UUID originalRequestId;
    @Column(name = "project_id", nullable = false)
    private UUID projectId;
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "budget_id", nullable = false)
    private Budget budget;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "suggested_category_id")
    private Category suggestedCategory;
    @Column(name = "suggestion_confidence")
    private Double suggestionConfidence;
    @Column(name = "suggestion_model_version", length = 255)
    private String suggestionModelVersion;
    @Column(name = "suggestion_explanation", columnDefinition = "text")
    private String suggestionExplanation;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "allocation_id")
    private Allocation allocation;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ReviewType type;
    @Column(name = "title", length = 200)
    private String title;
    @Column(name = "reason", columnDefinition = "text")
    private String reason;
    @Column(name = "requested_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal requestedAmount;
    private Instant deadline;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @AssertTrue(message = "Review amount must use the budget currency's precision")
    @Transient
    public boolean isCurrencyPrecisionValid() {
        return budget != null && CurrencyPrecision.isValid(budget.getCurrency(), requestedAmount);
    }
}