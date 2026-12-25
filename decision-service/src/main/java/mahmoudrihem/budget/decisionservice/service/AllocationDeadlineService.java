package mahmoudrihem.budget.decisionservice.service;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationOutboxPublisher;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AllocationDeadlineService {
    private static final UUID SYSTEM_ACTOR_ID = new UUID(0, 0);

    private final AllocationRepository allocationRepository;
    private final ReviewRepository reviewRepository;
    private final ExpenseAllocationOutboxPublisher expenseOutboxPublisher;
    private final BudgetAuditPublisher auditPublisher;

    public AllocationDeadlineService(
            AllocationRepository allocationRepository,
            ReviewRepository reviewRepository,
            ExpenseAllocationOutboxPublisher expenseOutboxPublisher,
            BudgetAuditPublisher auditPublisher
    ) {
        this.allocationRepository = allocationRepository;
        this.reviewRepository = reviewRepository;
        this.expenseOutboxPublisher = expenseOutboxPublisher;
        this.auditPublisher = auditPublisher;
    }

    @Transactional
    public int expireDueAllocations(Instant now) {
        List<Allocation> dueAllocations = allocationRepository.lockDueAllocationsForExpiryNotification(
                now, PageRequest.of(0, 100));
        int processedCount = 0;
        for (Allocation allocation : dueAllocations) {
            if (expireIfDue(allocation, now)) {
                processedCount++;
            }
        }
        return processedCount;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean expireIfDue(Allocation allocation, Instant now) {
        if (allocation.getCompletedAt() != null || allocation.getDeadline().isAfter(now)
                || allocation.getExpiryNotifiedAt() != null) {
            return false;
        }

        boolean finalReviewPending = reviewRepository.existsByAllocation_IdAndType(
                allocation.getId(), ReviewType.FINAL_SPENDING);
        boolean fundingReviewPending = reviewRepository.existsByAllocation_IdAndType(
                allocation.getId(), ReviewType.ADDITIONAL_FUNDING);
        if (fundingReviewPending) {
            allocation.setStatus(AllocationStatus.AWAITING_MANAGER_REVIEW);
        } else if (finalReviewPending) {
            allocation.setStatus(AllocationStatus.EXPIRED);
        } else {
            allocation.setStatus(AllocationStatus.AWAITING_FINAL_AMOUNT);
        }
        allocation.setExpiryNotifiedAt(now);
        allocation.setUpdatedAt(now);
        if (!finalReviewPending) {
            expenseOutboxPublisher.publishExpired(allocation, null, now);
        }

        String action = fundingReviewPending
                ? "ALLOCATION_EXPIRED_DURING_ADDITIONAL_FUNDING_REVIEW"
                : finalReviewPending ? "ALLOCATION_EXPIRED_DURING_FINAL_REVIEW" : "ALLOCATION_EXPIRED";
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "ALLOCATION", allocation.getId().toString(), action,
                allocation.getCategory().getBudget().getProjectId(), SYSTEM_ACTOR_ID, BudgetRole.SYSTEM,
                now, null, Map.of(
                        "status", allocation.getStatus().name(),
                        "additionalFundingReviewPending", Boolean.toString(fundingReviewPending),
                        "finalSpendingReviewPending", Boolean.toString(finalReviewPending)
                )
        ));
        return true;
    }
}