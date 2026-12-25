package mahmoudrihem.budget.decisionservice.service;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.expense.ExpenseDecisionOutboxPublisher;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReviewService {
    private final ReviewRepository reviewRepository;
    private final CategoryRepository categoryRepository;
    private final AllocationRepository allocationRepository;
    private final ExpenseDecisionOutboxPublisher decisionOutboxPublisher;
    private final BudgetAuditPublisher auditPublisher;

    public ReviewService(
            ReviewRepository reviewRepository,
            CategoryRepository categoryRepository,
            AllocationRepository allocationRepository,
            ExpenseDecisionOutboxPublisher decisionOutboxPublisher,
            BudgetAuditPublisher auditPublisher
    ) {
        this.reviewRepository = reviewRepository;
        this.categoryRepository = categoryRepository;
        this.allocationRepository = allocationRepository;
        this.decisionOutboxPublisher = decisionOutboxPublisher;
        this.auditPublisher = auditPublisher;
    }

    @Transactional
    public List<ReviewView> listPendingReviews(BudgetAccessContext actor) {
        requireManager(actor);
        List<Review> reviews = actor.assignedProjectIds().isEmpty()
                ? List.of()
                : reviewRepository.findByProjectIdInAndTypeOrderByCreatedAtAsc(
                        actor.assignedProjectIds(), ReviewType.INITIAL_SUBMISSION);
        List<ReviewView> views = reviews.stream().map(ReviewService::toView).toList();
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "REVIEW_COLLECTION", "", "EXPENSE_REVIEWS_LISTED", null,
                actor.actorId(), actor.role(), Instant.now(), actor.correlationId(),
                Map.of("reviewCount", Integer.toString(views.size()))
        ));
        return views;
    }

    @Transactional
    public ReviewView getPendingReview(UUID reviewId, BudgetAccessContext actor) {
        Review review = findPendingReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        auditPublisher.publish(reviewAudit("EXPENSE_REVIEW_READ", review, actor, Map.of()));
        return toView(review);
    }

    @Transactional
    public ReviewDecisionView approve(UUID reviewId, ApproveReviewRequest request, BudgetAccessContext actor) {
        if (request == null || request.categoryId() == null || request.deadline() == null) {
            throw invalidRequest("A category and deadline are required to approve a review");
        }
        Review review = lockPendingReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        preventSelfApproval(review, actor);
        Instant now = Instant.now();
        if (!request.deadline().isAfter(now)) {
            throw invalidRequest("Allocation deadline must be later than approval time");
        }

        Category category = categoryRepository.lockById(request.categoryId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.CATEGORY_NOT_FOUND,
                        "Category not found: " + request.categoryId()));
        if (!category.getBudget().getId().equals(review.getBudget().getId())) {
            throw new BudgetException(BudgetException.Code.CATEGORY_NOT_IN_BUDGET,
                    "The selected category does not belong to the request's project budget");
        }
        if (category.isArchived()) {
            throw new BudgetException(BudgetException.Code.CATEGORY_ARCHIVED,
                    "An archived category cannot receive a new allocation");
        }
        if (!CurrencyPrecision.isValid(category.getBudget().getCurrency(), review.getRequestedAmount())) {
            throw new BudgetException(BudgetException.Code.INVALID_AMOUNT,
                    "Requested amount does not use the budget currency's precision");
        }

        BigDecimal committed = allocationRepository.sumCommittedAmountByCategoryId(category.getId());
        if (committed == null) {
            committed = BigDecimal.ZERO;
        }
        BigDecimal available = category.getLimitAmount().subtract(committed);
        if (available.compareTo(review.getRequestedAmount()) < 0) {
            throw new BudgetException(BudgetException.Code.CATEGORY_CAPACITY_INSUFFICIENT,
                    "The selected category does not have enough available capacity; the review remains pending");
        }

        Allocation allocation = new Allocation();
        allocation.setId(UUID.randomUUID());
        allocation.setCategory(category);
        allocation.setOriginalRequestId(review.getOriginalRequestId());
        allocation.setEmployeeId(review.getEmployeeId());
        allocation.setApprovedAmount(review.getRequestedAmount());
        allocation.setDeadline(request.deadline());
        allocation.setStatus(AllocationStatus.ACTIVE);
        allocation.setCreatedAt(now);
        allocation.setUpdatedAt(now);
        allocationRepository.saveAndFlush(allocation);

        decisionOutboxPublisher.publishApproval(review, allocation, actor.correlationId(), now);
        auditPublisher.publish(reviewAudit("EXPENSE_REVIEW_APPROVED", review, actor, Map.of(
                "allocationId", allocation.getId().toString(),
                "categoryId", category.getId().toString(),
                "approvedAmount", allocation.getApprovedAmount().toPlainString(),
                "deadline", allocation.getDeadline().toString()
        )));
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "ALLOCATION", allocation.getId().toString(), "ALLOCATION_CREATED",
                review.getProjectId(), actor.actorId(), actor.role(), now, actor.correlationId(),
                Map.of(
                        "originalRequestId", allocation.getOriginalRequestId().toString(),
                        "employeeId", allocation.getEmployeeId().toString(),
                        "categoryId", category.getId().toString(),
                        "approvedAmount", allocation.getApprovedAmount().toPlainString(),
                        "deadline", allocation.getDeadline().toString(),
                        "status", allocation.getStatus().name()
                )
        ));
        reviewRepository.delete(review);
        return new ReviewDecisionView("APPROVED", review.getOriginalRequestId(), allocation.getId(),
                category.getId(), allocation.getApprovedAmount(), allocation.getDeadline(), null);
    }

    @Transactional
    public ReviewDecisionView reject(UUID reviewId, RejectReviewRequest request, BudgetAccessContext actor) {
        if (request == null || request.reason() == null || request.reason().isBlank()
                || request.reason().length() > 2000) {
            throw invalidRequest("A rejection reason between 1 and 2000 characters is required");
        }
        Review review = lockPendingReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        preventSelfApproval(review, actor);
        Instant now = Instant.now();
        String reason = request.reason().strip();
        decisionOutboxPublisher.publishRejection(review, reason, actor.correlationId(), now);
        auditPublisher.publish(reviewAudit("EXPENSE_REVIEW_REJECTED", review, actor, Map.of("reason", reason)));
        reviewRepository.delete(review);
        return new ReviewDecisionView("REJECTED", review.getOriginalRequestId(), null, null, null, null,
                "MANAGER_REJECTED");
    }

    private Review findPendingReview(UUID reviewId) {
        if (reviewId == null) {
            throw invalidRequest("A review ID is required");
        }
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                        "Pending review not found: " + reviewId));
        if (review.getType() != ReviewType.INITIAL_SUBMISSION) {
            throw new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                    "Pending initial review not found: " + reviewId);
        }
        return review;
    }

    private Review lockPendingReview(UUID reviewId) {
        if (reviewId == null) {
            throw invalidRequest("A review ID is required");
        }
        Review review = reviewRepository.lockById(reviewId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                        "Pending review not found: " + reviewId));
        if (review.getType() != ReviewType.INITIAL_SUBMISSION) {
            throw new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                    "Pending initial review not found: " + reviewId);
        }
        return review;
    }

    private static void preventSelfApproval(Review review, BudgetAccessContext actor) {
        if (review.getEmployeeId().equals(actor.actorId())) {
            throw new BudgetException(BudgetException.Code.SELF_APPROVAL,
                    "A manager cannot decide their own expense request");
        }
    }

    private static void requireManager(BudgetAccessContext actor) {
        if (actor == null || (actor.role() != BudgetRole.PROJECT_MANAGER && actor.role() != BudgetRole.ADMINISTRATOR)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN,
                    "Only assigned project managers or administrators may review expense requests");
        }
    }

    private static void authorizeProject(BudgetAccessContext actor, UUID projectId) {
        requireManager(actor);
        if (!actor.assignedProjectIds().contains(projectId)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN,
                    "The caller is not assigned to this project");
        }
    }

    private static BudgetAuditRecord reviewAudit(
            String action, Review review, BudgetAccessContext actor, Map<String, String> details
    ) {
        return new BudgetAuditRecord(
                UUID.randomUUID(), "EXPENSE_REVIEW", review.getId().toString(), action, review.getProjectId(),
                actor.actorId(), actor.role(), Instant.now(), actor.correlationId(), details
        );
    }

    private static ReviewView toView(Review review) {
        Category suggestedCategory = review.getSuggestedCategory();
        return new ReviewView(
                review.getId(), review.getOriginalRequestId(), review.getEmployeeId(), review.getProjectId(),
                review.getBudget().getId(), review.getRequestedAmount(), review.getBudget().getCurrency(),
                suggestedCategory == null ? null : suggestedCategory.getId(),
                suggestedCategory == null ? null : suggestedCategory.getName(), review.getSuggestionConfidence(),
                review.getSuggestionModelVersion(), review.getSuggestionExplanation(), review.getCreatedAt()
        );
    }

    private static BudgetException invalidRequest(String message) {
        return new BudgetException(BudgetException.Code.INVALID_REQUEST, message);
    }
}
