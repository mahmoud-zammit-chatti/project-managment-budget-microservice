package mahmoudrihem.budget.decisionservice.ai;

import mahmoudrihem.budget.decisionservice.domain.AiClassificationWork;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.repository.AiClassificationWorkRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Service
public class AiClassificationWorkService {
    private static final TypeReference<List<CategoryCandidate>> CANDIDATE_TYPE = new TypeReference<>() { };

    private final AiClassificationWorkRepository workRepository;
    private final CategoryRepository categoryRepository;
    private final ReviewRepository reviewRepository;
    private final ObjectMapper objectMapper;
    private final int batchSize;
    private final int maxAttempts;
    private final long initialRetryDelayMs;
    private final long maxRetryDelayMs;
    private final long leaseMs;

    public AiClassificationWorkService(
            AiClassificationWorkRepository workRepository,
            CategoryRepository categoryRepository,
            ReviewRepository reviewRepository,
            ObjectMapper objectMapper,
            @Value("${decision-service.ai.grpc.batch-size:10}") int batchSize,
            @Value("${decision-service.ai.grpc.max-attempts:6}") int maxAttempts,
            @Value("${decision-service.ai.grpc.retry-initial-delay-ms:1000}") long initialRetryDelayMs,
            @Value("${decision-service.ai.grpc.retry-max-delay-ms:60000}") long maxRetryDelayMs,
            @Value("${decision-service.ai.grpc.lease-ms:10000}") long leaseMs
    ) {
        if (batchSize < 1 || maxAttempts < 1 || initialRetryDelayMs < 1
                || maxRetryDelayMs < initialRetryDelayMs || leaseMs < 1) {
            throw new IllegalArgumentException("Invalid AI classification work configuration");
        }
        this.workRepository = workRepository;
        this.categoryRepository = categoryRepository;
        this.reviewRepository = reviewRepository;
        this.objectMapper = objectMapper;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.initialRetryDelayMs = initialRetryDelayMs;
        this.maxRetryDelayMs = maxRetryDelayMs;
        this.leaseMs = leaseMs;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(UUID requestId, Review review, Budget budget, String title, String reason, Instant now) {
        List<CategoryCandidate> candidates = categoryRepository.findByBudgetId(budget.getId()).stream()
                .filter(category -> !category.isArchived())
                .map(category -> new CategoryCandidate(category.getId(), category.getName()))
                .toList();
        if (candidates.isEmpty()) {
            return;
        }

        AiClassificationWork work = new AiClassificationWork();
        work.setId(UUID.randomUUID());
        work.setRequestId(requestId);
        work.setReviewId(review.getId());
        work.setProjectId(review.getProjectId());
        work.setBudgetId(budget.getId());
        work.setTitle(title);
        work.setReason(reason);
        work.setCandidateCategories(serializeCandidates(candidates));
        work.setIdempotencyKey(requestId.toString());
        work.setStatus(AiClassificationStatus.PENDING);
        work.setAttemptCount(0);
        work.setNextAttemptAt(now);
        work.setCreatedAt(now);
        workRepository.save(work);
    }

    @Transactional
    public List<ClassificationTask> claimDueBatch() {
        Instant now = Instant.now();
        List<AiClassificationWork> expired = workRepository.lockExpiredClaims(
                AiClassificationStatus.PROCESSING, now, PageRequest.of(0, batchSize));
        for (AiClassificationWork work : expired) {
            work.setLeaseExpiresAt(null);
            if (work.getAttemptCount() >= maxAttempts) {
                markFailed(work, "AI classification worker lease expired after the final attempt");
            } else {
                work.setStatus(AiClassificationStatus.RETRY);
                work.setNextAttemptAt(now);
                work.setLastError("AI classification worker lease expired before completion");
            }
        }
        workRepository.flush();

        List<AiClassificationWork> due = workRepository.lockDue(
                List.of(AiClassificationStatus.PENDING, AiClassificationStatus.RETRY), now,
                PageRequest.of(0, batchSize));
        for (AiClassificationWork work : due) {
            if (work.getAttemptCount() >= maxAttempts) {
                markFailed(work, "AI classification attempt limit has been reached");
                continue;
            }
            work.setStatus(AiClassificationStatus.PROCESSING);
            work.setAttemptCount(work.getAttemptCount() + 1);
            work.setLeaseExpiresAt(now.plusMillis(leaseMs));
        }
        return due.stream()
                .filter(work -> work.getStatus() == AiClassificationStatus.PROCESSING)
                .map(this::toTask)
                .toList();
    }

    @Transactional
    public void complete(UUID workId, CategoryRecommendation recommendation) {
        AiClassificationWork work = workRepository.lockById(workId).orElse(null);
        if (work == null || work.getStatus() != AiClassificationStatus.PROCESSING) {
            return;
        }
        if (isAllowedRecommendation(work, recommendation)) {
            reviewRepository.lockById(work.getReviewId()).ifPresent(review -> {
                if (review.getType() == ReviewType.INITIAL_SUBMISSION) {
                    categoryRepository.findById(recommendation.categoryId())
                            .filter(category -> !category.isArchived() && category.getBudget().getId().equals(work.getBudgetId()))
                            .ifPresent(category -> {
                                review.setSuggestedCategory(category);
                                review.setSuggestionConfidence(recommendation.confidence());
                                review.setSuggestionModelVersion(recommendation.modelVersion());
                                review.setSuggestionExplanation(recommendation.explanation());
                            });
                }
            });
        } else {
            work.setLastError("AI returned an invalid or out-of-candidate recommendation");
        }
        work.setStatus(AiClassificationStatus.COMPLETED);
        work.setCompletedAt(Instant.now());
        work.setLeaseExpiresAt(null);
        work.setNextAttemptAt(null);
    }

    @Transactional
    public void recordFailure(UUID workId, RuntimeException exception) {
        AiClassificationWork work = workRepository.lockById(workId).orElse(null);
        if (work == null || work.getStatus() != AiClassificationStatus.PROCESSING) {
            return;
        }
        String message = exception.getClass().getSimpleName() + ": " + String.valueOf(exception.getMessage());
        work.setLastError(message.substring(0, Math.min(message.length(), 2000)));
        work.setLeaseExpiresAt(null);
        if (work.getAttemptCount() >= maxAttempts) {
            markFailed(work, work.getLastError());
            return;
        }
        work.setStatus(AiClassificationStatus.RETRY);
        work.setNextAttemptAt(Instant.now().plusMillis(retryDelay(work.getAttemptCount())));
    }

    private ClassificationTask toTask(AiClassificationWork work) {
        try {
            List<CategoryCandidate> candidates = objectMapper.readValue(work.getCandidateCategories(), CANDIDATE_TYPE);
            return new ClassificationTask(work.getId(), work.getRequestId(), work.getIdempotencyKey(),
                    work.getProjectId(), work.getBudgetId(), work.getTitle(), work.getReason(), candidates);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not read persisted AI classification candidates", exception);
        }
    }

    private boolean isAllowedRecommendation(AiClassificationWork work, CategoryRecommendation recommendation) {
        if (recommendation == null || recommendation.categoryId() == null
                || !Double.isFinite(recommendation.confidence())
                || recommendation.confidence() < 0 || recommendation.confidence() > 1) {
            return false;
        }
        return candidates(work).stream().anyMatch(candidate -> candidate.categoryId().equals(recommendation.categoryId()));
    }

    private Collection<CategoryCandidate> candidates(AiClassificationWork work) {
        try {
            return objectMapper.readValue(work.getCandidateCategories(), CANDIDATE_TYPE);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not read persisted AI classification candidates", exception);
        }
    }

    private String serializeCandidates(List<CategoryCandidate> candidates) {
        try {
            return objectMapper.writeValueAsString(candidates);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not persist AI classification candidates", exception);
        }
    }

    private long retryDelay(int attemptCount) {
        long delay = initialRetryDelayMs;
        for (int attempt = 1; attempt < attemptCount && delay < maxRetryDelayMs; attempt++) {
            delay = delay > maxRetryDelayMs / 2 ? maxRetryDelayMs : delay * 2;
        }
        return Math.min(delay, maxRetryDelayMs);
    }

    private static void markFailed(AiClassificationWork work, String message) {
        work.setStatus(AiClassificationStatus.FAILED);
        work.setLastError(message);
        work.setLeaseExpiresAt(null);
        work.setNextAttemptAt(null);
    }

    public record ClassificationTask(
            UUID workId,
            UUID requestId,
            String idempotencyKey,
            UUID projectId,
            UUID budgetId,
            String title,
            String reason,
            List<CategoryCandidate> categories
    ) {
    }
}