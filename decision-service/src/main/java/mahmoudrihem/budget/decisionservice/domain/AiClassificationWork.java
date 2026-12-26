package mahmoudrihem.budget.decisionservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import mahmoudrihem.budget.decisionservice.ai.AiClassificationStatus;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "ai_classification_work")
public class AiClassificationWork {
    @Id
    private UUID id;
    @Column(name = "request_id", nullable = false, unique = true)
    private UUID requestId;
    @Column(name = "review_id", nullable = false)
    private UUID reviewId;
    @Column(name = "project_id", nullable = false)
    private UUID projectId;
    @Column(name = "budget_id", nullable = false)
    private UUID budgetId;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(nullable = false, columnDefinition = "text")
    private String reason;
    @Column(name = "candidate_categories", nullable = false, columnDefinition = "text")
    private String candidateCategories;
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AiClassificationStatus status;
    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;
    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;
}
