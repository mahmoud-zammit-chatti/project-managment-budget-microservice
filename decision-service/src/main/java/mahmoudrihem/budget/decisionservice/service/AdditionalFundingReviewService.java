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
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationOutboxPublisher;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.AdditionalFundingDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.AdditionalFundingReviewView;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveAdditionalFundingRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AdditionalFundingReviewService {
    private final ReviewRepository reviewRepository;
    private final AllocationRepository allocationRepository;
    private final CategoryRepository categoryRepository;
    private final BudgetRepository budgetRepository;
    private final AllocationDeadlineService deadlineService;
    private final ExpenseAllocationOutboxPublisher expenseOutboxPublisher;
    private final BudgetAuditPublisher auditPublisher;

    public AdditionalFundingReviewService(
            ReviewRepository reviewRepository,
            AllocationRepository allocationRepository,
            CategoryRepository categoryRepository,
            BudgetRepository budgetRepository,
            AllocationDeadlineService deadlineService,
            ExpenseAllocationOutboxPublisher expenseOutboxPublisher,
            BudgetAuditPublisher auditPublisher
    ) {
        this.reviewRepository = reviewRepository;
        this.allocationRepository = allocationRepository;
        this.categoryRepository = categoryRepository;
        this.budgetRepository = budgetRepository;
        this.deadlineService = deadlineService;
        this.expenseOutboxPublisher = expenseOutboxPublisher;
        this.auditPublisher = auditPublisher;
    }

    @Transactional
    public List<AdditionalFundingReviewView> listPending(BudgetAccessContext actor) {
        requireManager(actor);
        List<Review> reviews = actor.assignedProjectIds().isEmpty()
                ? List.of()
                : reviewRepository.findByProjectIdInAndTypeOrderByCreatedAtAsc(
                        actor.assignedProjectIds(), ReviewType.ADDITIONAL_FUNDING);
        List<AdditionalFundingReviewView> views = reviews.stream().map(AdditionalFundingReviewService::toView).toList();
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "ADDITIONAL_FUNDING_REVIEW_COLLECTION", "", "ADDITIONAL_FUNDING_REVIEWS_LISTED",
                null, actor.actorId(), actor.role(), Instant.now(), actor.correlationId(),
                Map.of("reviewCount", Integer.toString(views.size()))
        ));
        return views;
    }

    @Transactional
    public AdditionalFundingReviewView getPending(UUID reviewId, BudgetAccessContext actor) {
        Review review = findReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        auditPublisher.publish(reviewAudit("ADDITIONAL_FUNDING_REVIEW_READ", review, actor, Map.of()));
        return toView(review);
    }

    @Transactional
    public AdditionalFundingDecisionView approve(
            UUID reviewId, ApproveAdditionalFundingRequest request, BudgetAccessContext actor
    ) {
        if (request == null || request.deadline() == null) {
            throw invalidRequest("A new allocation deadline is required to approve additional funding");
        }
        Review candidate = findReview(reviewId);
        Allocation allocation = lockAllocation(candidate);
        Review review = lockReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        preventSelfApproval(review, actor);
        Instant now = Instant.now();
        deadlineService.expireIfDue(allocation, now);
        if (allocation.getCompletedAt() != null || allocation.getStatus() != AllocationStatus.AWAITING_MANAGER_REVIEW) {
            throw new BudgetException(BudgetException.Code.ALLOCATION_NOT_OPEN,
                    "The allocation is not awaiting an additional-funding decision");
        }
        if (!request.deadline().isAfter(now) || !request.deadline().isAfter(allocation.getDeadline())) {
            throw invalidRequest("The extended deadline must be later than both now and the current deadline");
        }
        if (!CurrencyPrecision.isValid(allocation.getCategory().getBudget().getCurrency(), review.getRequestedAmount())) {
            throw new BudgetException(BudgetException.Code.INVALID_AMOUNT,
                    "Requested increase does not use the budget currency's precision");
        }

        Budget budget = budgetRepository.lockById(allocation.getCategory().getBudget().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.NOT_FOUND, "Budget not found for allocation"));
        Category category = categoryRepository.lockById(allocation.getCategory().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.CATEGORY_NOT_FOUND,
                        "Allocation category was not found"));
        if (category.isArchived()) {
            throw new BudgetException(BudgetException.Code.CATEGORY_ARCHIVED,
                    "An archived category cannot receive additional funding");
        }
        BigDecimal available = category.getLimitAmount().min(budget.getTotalAmount());
        if (available.compareTo(review.getRequestedAmount()) < 0) {
            throw new BudgetException(BudgetException.Code.CATEGORY_CAPACITY_INSUFFICIENT,
                    "The category does not have enough available capacity; the funding review remains pending");
        }

        BigDecimal previousAmount = allocation.getApprovedAmount();
        Instant previousDeadline = allocation.getDeadline();
        BigDecimal newAmount = previousAmount.add(review.getRequestedAmount());
        if (!CurrencyPrecision.isValid(category.getBudget().getCurrency(), newAmount)) {
            throw new BudgetException(BudgetException.Code.INVALID_AMOUNT,
                    "Updated allocation does not use the budget currency's precision");
        }

        Review finalReview = reviewRepository.findByAllocation_IdAndType(allocation.getId(), ReviewType.FINAL_SPENDING)
                .stream().findFirst().orElse(null);
        UUID invalidatedFinalSubmissionId = finalReview == null ? null : finalReview.getRequestId();
        if (finalReview != null || allocation.getFinalSubmissionNotBefore() != null) {
            allocation.setFinalSubmissionNotBefore(request.deadline());
        }
        category.setLimitAmount(category.getLimitAmount().subtract(review.getRequestedAmount()));
        category.setUpdatedAt(now);
        budget.setTotalAmount(budget.getTotalAmount().subtract(review.getRequestedAmount()));
        budget.setUpdatedAt(now);
        allocation.setApprovedAmount(newAmount);
        allocation.setDeadline(request.deadline());
        allocation.setStatus(AllocationStatus.ACTIVE);
        allocation.setExpiryNotifiedAt(null);
        allocation.setUpdatedAt(now);
        if (finalReview != null) {
            reviewRepository.delete(finalReview);
            auditPublisher.publish(reviewAudit("FINAL_SPENDING_REVIEW_INVALIDATED_BY_ADDITIONAL_FUNDING",
                    finalReview, actor, Map.of(
                            "fundingRequestId", review.getRequestId().toString(),
                            "newDeadline", request.deadline().toString()
                    )));
        }

        expenseOutboxPublisher.publishAdditionalFundingApproved(
                review, allocation, invalidatedFinalSubmissionId, actor.correlationId(), now);
        auditPublisher.publish(reviewAudit("ADDITIONAL_FUNDING_APPROVED", review, actor, Map.of(
                "previousApprovedAmount", previousAmount.toPlainString(),
                "additionalAmount", review.getRequestedAmount().toPlainString(),
                "approvedAmount", newAmount.toPlainString(),
                "previousDeadline", previousDeadline.toString(),
                "deadline", request.deadline().toString()
        )));
        Map<String, String> details = new java.util.LinkedHashMap<>();
        details.put("fundingRequestId", review.getRequestId().toString());
        details.put("previousApprovedAmount", previousAmount.toPlainString());
        details.put("additionalAmount", review.getRequestedAmount().toPlainString());
        details.put("approvedAmount", newAmount.toPlainString());
        details.put("previousDeadline", previousDeadline.toString());
        details.put("deadline", request.deadline().toString());
        details.put("status", allocation.getStatus().name());
        if (invalidatedFinalSubmissionId != null) {
            details.put("invalidatedFinalSubmissionId", invalidatedFinalSubmissionId.toString());
        }
        auditPublisher.publish(allocationAudit("ALLOCATION_ADDITIONAL_FUNDING_APPROVED", allocation, actor, now, details));
        reviewRepository.delete(review);
        return new AdditionalFundingDecisionView("APPROVED", review.getRequestId(), allocation.getOriginalRequestId(),
                allocation.getId(), review.getRequestedAmount(), allocation.getApprovedAmount(), allocation.getDeadline(),
                allocation.getStatus(), null, invalidatedFinalSubmissionId);
    }

    @Transactional
    public AdditionalFundingDecisionView reject(
            UUID reviewId, RejectReviewRequest request, BudgetAccessContext actor
    ) {
        if (request == null || request.reason() == null || request.reason().isBlank()
                || request.reason().length() > 2000) {
            throw invalidRequest("A rejection reason between 1 and 2000 characters is required");
        }
        Review candidate = findReview(reviewId);
        Allocation allocation = lockAllocation(candidate);
        Review review = lockReview(reviewId);
        authorizeProject(actor, review.getProjectId());
        preventSelfApproval(review, actor);
        Instant now = Instant.now();
        deadlineService.expireIfDue(allocation, now);
        if (allocation.getCompletedAt() != null || allocation.getStatus() != AllocationStatus.AWAITING_MANAGER_REVIEW) {
            throw new BudgetException(BudgetException.Code.ALLOCATION_NOT_OPEN,
                    "The allocation is not awaiting an additional-funding decision");
        }

        String reason = request.reason().strip();
        boolean finalReviewPending = reviewRepository.existsByAllocation_IdAndType(
                allocation.getId(), ReviewType.FINAL_SPENDING);
        AllocationStatus resumedStatus = allocation.getDeadline().isAfter(now)
                ? AllocationStatus.ACTIVE
                : finalReviewPending ? AllocationStatus.EXPIRED : AllocationStatus.AWAITING_FINAL_AMOUNT;
        allocation.setStatus(resumedStatus);
        allocation.setUpdatedAt(now);
        expenseOutboxPublisher.publishAdditionalFundingManagerRejection(review, allocation, reason,
                actor.correlationId(), now);
        auditPublisher.publish(reviewAudit("ADDITIONAL_FUNDING_REJECTED", review, actor, Map.of("reason", reason)));
        auditPublisher.publish(allocationAudit("ALLOCATION_ADDITIONAL_FUNDING_REJECTED", allocation, actor, now, Map.of(
                "fundingRequestId", review.getRequestId().toString(),
                "reason", reason,
                "status", resumedStatus.name()
        )));
        reviewRepository.delete(review);
        return new AdditionalFundingDecisionView("REJECTED", review.getRequestId(), allocation.getOriginalRequestId(),
                allocation.getId(), review.getRequestedAmount(), allocation.getApprovedAmount(), allocation.getDeadline(),
                allocation.getStatus(), "MANAGER_REJECTED", null);
    }

    private Review findReview(UUID reviewId) {
        if (reviewId == null) {
            throw invalidRequest("A review ID is required");
        }
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                        "Additional-funding review not found: " + reviewId));
        if (review.getType() != ReviewType.ADDITIONAL_FUNDING) {
            throw new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                    "Additional-funding review not found: " + reviewId);
        }
        return review;
    }

    private Review lockReview(UUID reviewId) {
        Review review = reviewRepository.lockById(reviewId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                        "Additional-funding review not found: " + reviewId));
        if (review.getType() != ReviewType.ADDITIONAL_FUNDING) {
            throw new BudgetException(BudgetException.Code.REVIEW_NOT_FOUND,
                    "Additional-funding review not found: " + reviewId);
        }
        return review;
    }

    private Allocation lockAllocation(Review review) {
        return allocationRepository.lockById(review.getAllocation().getId())
                .orElseThrow(() -> new BudgetException(BudgetException.Code.ALLOCATION_NOT_FOUND,
                        "Allocation not found for additional-funding review"));
    }

    private static AdditionalFundingReviewView toView(Review review) {
        Allocation allocation = review.getAllocation();
        Category category = allocation.getCategory();
        return new AdditionalFundingReviewView(
                review.getId(), review.getRequestId(), allocation.getOriginalRequestId(), allocation.getId(),
                review.getEmployeeId(), review.getProjectId(), category.getId(), category.getName(),
                allocation.getApprovedAmount(), allocation.getAmountSpent(), review.getRequestedAmount(),
                review.getBudget().getCurrency(), allocation.getDeadline(), review.getCreatedAt()
        );
    }

    private static void preventSelfApproval(Review review, BudgetAccessContext actor) {
        if (review.getEmployeeId().equals(actor.actorId())) {
            throw new BudgetException(BudgetException.Code.SELF_APPROVAL,
                    "A manager cannot decide their own funding request");
        }
    }

    private static void requireManager(BudgetAccessContext actor) {
        if (actor == null || (actor.role() != BudgetRole.PROJECT_MANAGER && actor.role() != BudgetRole.ADMINISTRATOR)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN,
                    "Only assigned project managers or administrators may review additional funding");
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

    private static BudgetException invalidRequest(String message) {
        return new BudgetException(BudgetException.Code.INVALID_REQUEST, message);
    }
}