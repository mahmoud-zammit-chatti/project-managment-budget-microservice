package mahmoudrihem.budget.aiservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_classifications", uniqueConstraints =
        @UniqueConstraint(name = "uq_ai_classifications_idempotency_key", columnNames = "idempotency_key"))
public class CategoryClassificationEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false)
    private UUID requestId;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "budget_id", nullable = false)
    private UUID budgetId;

    @Column(name = "idempotency_key", nullable = false, length = 255)
    private String idempotencyKey;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;

    @Column(name = "request_payload", nullable = false)
    private byte[] requestPayload;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    @Column(name = "model_version", nullable = false, length = 255)
    private String modelVersion;

    @Column(name = "explanation", nullable = false, length = 4000)
    private String explanation;

    @Column(name = "classified_at", nullable = false)
    private Instant classifiedAt;

    protected CategoryClassificationEntity() {}

    public CategoryClassificationEntity(UUID requestId, UUID projectId, UUID budgetId, String idempotencyKey,
                                        String title, String reason, byte[] requestPayload, UUID categoryId,
                                        double confidence, String modelVersion, String explanation, Instant classifiedAt) {
        this.requestId = requestId;
        this.projectId = projectId;
        this.budgetId = budgetId;
        this.idempotencyKey = idempotencyKey;
        this.title = title;
        this.reason = reason;
        this.requestPayload = requestPayload.clone();
        this.categoryId = categoryId;
        this.confidence = confidence;
        this.modelVersion = modelVersion;
        this.explanation = explanation;
        this.classifiedAt = classifiedAt;
    }

    public byte[] getRequestPayload() {
        return requestPayload.clone();
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public double getConfidence() {
        return confidence;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    public String getExplanation() {
        return explanation;
    }
}