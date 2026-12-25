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
        List<Allocation> dueAllocations = allocationRepository.lockDueActiveAllocations(now, PageRequest.of(0, 100));
        int expiredCount = 0;
        for (Allocation allocation : dueAllocations) {
            if (allocation.getStatus() != AllocationStatus.ACTIVE || allocation.getDeadline().isAfter(now)) {
                continue;
            }
            boolean finalReviewPending = reviewRepository.existsByAllocation_IdAndType(
                    allocation.getId(), ReviewType.FINAL_SPENDING);
            allocation.setStatus(finalReviewPending ? AllocationStatus.EXPIRED : AllocationStatus.AWAITING_FINAL_AMOUNT);
            allocation.setUpdatedAt(now);
            if (!finalReviewPending) {
                expenseOutboxPublisher.publishExpired(allocation, null, now);
            }
            auditPublisher.publish(new BudgetAuditRecord(
                    UUID.randomUUID(), "ALLOCATION", allocation.getId().toString(),
                    finalReviewPending ? "ALLOCATION_EXPIRED_DURING_FINAL_REVIEW" : "ALLOCATION_EXPIRED",
                    allocation.getCategory().getBudget().getProjectId(), SYSTEM_ACTOR_ID, BudgetRole.SYSTEM,
                    now, null, Map.of("status", allocation.getStatus().name())
            ));
            expiredCount++;
        }
        return expiredCount;
    }
}
