package mahmoudrihem.budget.decisionservice.service;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.expense.ExpenseDecisionOutboxPublisher;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationOutboxPublisher;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewView;
import mahmoudrihem.budget.decisionservice.service.dto.FinalSpendingDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.FinalSpendingReviewView;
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
    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final AllocationRepository allocationRepository;
    private final ExpenseDecisionOutboxPublisher decisionOutboxPublisher;
    private final ExpenseAllocationOutboxPublisher allocationOutboxPublisher;
    private final BudgetAuditPublisher auditPublisher;

    public ReviewService(
            ReviewRepository reviewRepository,
            BudgetRepository budgetRepository,
            CategoryRepository categoryRepository,
            AllocationRepository allocationRepository,
            ExpenseDecisionOutboxPublisher decisionOutboxPublisher,
            ExpenseAllocationOutboxPublisher allocationOutboxPublisher,
            BudgetAuditPublisher auditPublisher
    ) {
        this.reviewRepository = reviewRepository;
        this.budgetRepository = budgetRepository;
        this.categoryRepository = categoryRepository;
        this.allocationRepository = allocationRepository;
        this.decisionOutboxPublisher = decisionOutboxPublisher;
        this.allocationOutboxPublisher = allocationOutboxPublisher;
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
    public List<FinalSpendingReviewView> listPendingFinalSpendingReviews(BudgetAccessContext actor) {
        requireManager(actor);
        List<Review> reviews = actor.assignedProjectIds().isEmpty()
                ? List.of()
                : reviewRepository.findByProjectIdInAndTypeOrderByCreatedAtAsc(
                        actor.assignedProjectIds(), ReviewType.FINAL_SPENDING);
        List<FinalSpendingReviewView> views = reviews.stream().map(ReviewService::toFinalSpendingView).toList();
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "FINAL_SPENDING_REVIEW_COLLECTION", "", "FINAL_SPENDING_REVIEWS_LISTED", null,
                actor.actorId(), actor.role(), Instant.now(), actor.correlationId(),
                Map.of("reviewCount", Integer.toString(views.size()))
        ));
        return views;
    }

    @Transactional
    public FinalSpendingReviewView getPendingFinalSpendingReview(UUID reviewId, BudgetAccessContext actor) {
        Review review = lockFinalSpendingReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        auditPublisher.publish(reviewAudit("FINAL_SPENDING_REVIEW_READ", review, actor, Map.of()));
        return toFinalSpendingView(review);
    }

    @Transactional
    public FinalSpendingDecisionView approveFinalSpending(UUID reviewId, BudgetAccessContext actor) {
        Review candidate = findFinalSpendingReview(reviewId);
        Allocation allocation = allocationRepository.lockById(candidate.getAllocation().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.ALLOCATION_NOT_FOUND,
                        "Allocation not found for final spending review"));
        Review review = lockFinalSpendingReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        preventSelfApproval(review, actor);
        if (reviewRepository.existsByAllocation_IdAndType(allocation.getId(), ReviewType.ADDITIONAL_FUNDING)) {
            throw new BudgetException(BudgetException.Code.ALLOCATION_NOT_OPEN,
                    "The additional-funding request must be decided before closing the allocation");
        }
        if (allocation.getCompletedAt() != null || !CurrencyPrecision.isValid(
                allocation.getCategory().getBudget().getCurrency(), review.getRequestedAmount())
                || review.getRequestedAmount().compareTo(allocation.getApprovedAmount()) > 0) {
            throw new BudgetException(BudgetException.Code.ALLOCATION_NOT_OPEN,
                    "The allocation cannot be settled with this final amount");
        }

        Instant now = Instant.now();
        Budget budget = budgetRepository.lockById(allocation.getCategory().getBudget().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.NOT_FOUND, "Budget not found for allocation"));
        Category category = categoryRepository.lockById(allocation.getCategory().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.CATEGORY_NOT_FOUND, "Allocation category was not found"));
        BigDecimal releasedAmount = allocation.getApprovedAmount().subtract(review.getRequestedAmount());
        category.setLimitAmount(category.getLimitAmount().add(releasedAmount));
        category.setUpdatedAt(now);
        budget.setTotalAmount(budget.getTotalAmount().add(releasedAmount));
        budget.setUpdatedAt(now);
        allocation.setFinalSpentAmount(review.getRequestedAmount());
        allocation.setAmountSpent(review.getRequestedAmount());
        allocation.setCompletedAt(now);
        allocation.setStatus(allocation.getDeadline().isAfter(now) ? AllocationStatus.CLOSED : AllocationStatus.EXPIRED);
        allocation.setFinalSubmissionNotBefore(null);
        allocation.setUpdatedAt(now);
        allocationOutboxPublisher.publishFinalAmountApproved(
                review, releasedAmount, actor.actorId(), actor.correlationId(), now);
        auditPublisher.publish(reviewAudit("FINAL_SPENDING_APPROVED", review, actor, Map.of(
                "allocationId", allocation.getId().toString(),
                "finalSpentAmount", review.getRequestedAmount().toPlainString(),
                "releasedAmount", releasedAmount.toPlainString(),
                "allocationStatus", allocation.getStatus().name()
        )));
        auditPublisher.publish(allocationAudit("ALLOCATION_FINAL_SPENDING_APPROVED", allocation, actor, now, Map.of(
                "finalSpentAmount", review.getRequestedAmount().toPlainString(),
                "releasedAmount", releasedAmount.toPlainString(),
                "status", allocation.getStatus().name()
        )));
        reviewRepository.delete(review);
        return new FinalSpendingDecisionView("APPROVED", review.getOriginalRequestId(), allocation.getId(),
                review.getRequestedAmount(), releasedAmount, allocation.getStatus(), now, null);
    }

    @Transactional
    public FinalSpendingDecisionView rejectFinalSpending(
            UUID reviewId, RejectReviewRequest request, BudgetAccessContext actor
    ) {
        if (request == null || request.reason() == null || request.reason().isBlank()
                || request.reason().length() > 2000) {
            throw invalidRequest("A rejection reason between 1 and 2000 characters is required");
        }
        Review candidate = findFinalSpendingReview(reviewId);
        Allocation allocation = allocationRepository.lockById(candidate.getAllocation().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.ALLOCATION_NOT_FOUND,
                        "Allocation not found for final spending review"));
        Review review = lockFinalSpendingReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        preventSelfApproval(review, actor);
        if (allocation.getCompletedAt() != null) {
            throw new BudgetException(BudgetException.Code.ALLOCATION_NOT_OPEN,
                    "The allocation has already been completed");
        }

        Instant now = Instant.now();
        String reason = request.reason().strip();
        boolean fundingReviewPending = reviewRepository.existsByAllocation_IdAndType(
                allocation.getId(), ReviewType.ADDITIONAL_FUNDING);
        allocation.setStatus(fundingReviewPending ? AllocationStatus.AWAITING_MANAGER_REVIEW
                : allocation.getDeadline().isAfter(now)
                ? AllocationStatus.ACTIVE : AllocationStatus.AWAITING_FINAL_AMOUNT);
        allocation.setUpdatedAt(now);
        allocationOutboxPublisher.publishFinalAmountRejected(
                review, reason, actor.actorId(), actor.correlationId(), now);
        auditPublisher.publish(reviewAudit("FINAL_SPENDING_REJECTED", review, actor, Map.of("reason", reason)));
        auditPublisher.publish(allocationAudit("ALLOCATION_FINAL_SPENDING_REJECTED", allocation, actor, now, Map.of(
                "reason", reason,
                "status", allocation.getStatus().name()
        )));
        reviewRepository.delete(review);
        return new FinalSpendingDecisionView("REJECTED", review.getOriginalRequestId(), allocation.getId(),
                review.getRequestedAmount(), BigDecimal.ZERO, allocation.getStatus(), null, "FINAL_AMOUNT_REJECTED");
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

        Budget budget = budgetRepository.lockById(review.getBudget().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.NOT_FOUND, "Budget not found for review"));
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

        BigDecimal available = category.getLimitAmount().min(budget.getTotalAmount());
        if (available.compareTo(review.getRequestedAmount()) < 0) {
            throw new BudgetException(BudgetException.Code.CATEGORY_CAPACITY_INSUFFICIENT,
                    "The selected category does not have enough available capacity; the review remains pending");
        }

        category.setLimitAmount(category.getLimitAmount().subtract(review.getRequestedAmount()));
        category.setUpdatedAt(now);
        budget.setTotalAmount(budget.getTotalAmount().subtract(review.getRequestedAmount()));
        budget.setUpdatedAt(now);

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

        decisionOutboxPublisher.publishApproval(review, allocation, actor.actorId(), actor.correlationId(), now);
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
        decisionOutboxPublisher.publishRejection(review, reason, actor.actorId(), actor.correlationId(), now);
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

    private Review lockFinalSpendingReview(UUID reviewId) {
        if (reviewId == null) {
            throw invalidRequest("A review ID is required");
        }
        Review review = reviewRepository.lockById(reviewId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                        "Pending final spending review not found: " + reviewId));
        if (review.getType() != ReviewType.FINAL_SPENDING) {
            throw new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                    "Pending final spending review not found: " + reviewId);
        }
        return review;
    }

    private Review findFinalSpendingReview(UUID reviewId) {
        if (reviewId == null) {
            throw invalidRequest("A review ID is required");
        }
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                        "Pending final spending review not found: " + reviewId));
        if (review.getType() != ReviewType.FINAL_SPENDING) {
            throw new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                    "Pending final spending review not found: " + reviewId);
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

    private static BudgetAuditRecord allocationAudit(
            String action, Allocation allocation, BudgetAccessContext actor, Instant now, Map<String, String> details
    ) {
        return new BudgetAuditRecord(
                UUID.randomUUID(), "ALLOCATION", allocation.getId().toString(), action,
                allocation.getCategory().getBudget().getProjectId(), actor.actorId(), actor.role(),
                now, actor.correlationId(), details
        );
    }

    private static ReviewView toView(Review review) {
        Category suggestedCategory = review.getSuggestedCategory();
        return new ReviewView(
                review.getId(), review.getOriginalRequestId(), review.getEmployeeId(), review.getProjectId(),
                review.getBudget().getId(), review.getTitle(), review.getReason(),
                review.getRequestedAmount(), review.getBudget().getCurrency(),
                suggestedCategory == null ? null : suggestedCategory.getId(),
                suggestedCategory == null ? null : suggestedCategory.getName(), review.getSuggestionConfidence(),
                review.getSuggestionModelVersion(), review.getSuggestionExplanation(), review.getCreatedAt()
        );
    }

    private static FinalSpendingReviewView toFinalSpendingView(Review review) {
        Allocation allocation = review.getAllocation();
        Category category = allocation.getCategory();
        return new FinalSpendingReviewView(
                review.getId(), review.getRequestId(), review.getOriginalRequestId(), allocation.getId(),
                review.getEmployeeId(), review.getProjectId(), category.getId(), category.getName(),
                allocation.getApprovedAmount(), allocation.getAmountSpent(), review.getRequestedAmount(),
                review.getBudget().getCurrency(), allocation.getDeadline(), review.getCreatedAt()
        );
    }

    private static BudgetException invalidRequest(String message) {
        return new BudgetException(BudgetException.Code.INVALID_REQUEST, message);
    }
}