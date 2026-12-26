package mahmoudrihem.budget.decisionservice.expense;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.domain.InboxEvent;
import mahmoudrihem.budget.decisionservice.domain.ProcessedRequest;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.InboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ProcessedRequestRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.AllocationDeadlineService;
import mahmoudrihem.budget.decisionservice.service.BudgetException;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class ExpenseAllocationIntakeService {
    public static final String SPENDING_UPDATE_EVENT_TYPE = "expense.allocation.spending-updated.v1";
    public static final String FINAL_AMOUNT_SUBMITTED_EVENT_TYPE = "expense.allocation.final-amount-submitted.v1";
    public static final String ADDITIONAL_FUNDING_REQUESTED_EVENT_TYPE = "expense.allocation.additional-funding-requested.v1";
    private static final UUID SYSTEM_ACTOR_ID = new UUID(0, 0);

    private final AllocationRepository allocationRepository;
    private final ReviewRepository reviewRepository;
    private final InboxEventRepository inboxEventRepository;
    private final ProcessedRequestRepository processedRequestRepository;
    private final BudgetAuditPublisher auditPublisher;
    private final ExpenseAllocationOutboxPublisher expenseOutboxPublisher;
    private final AllocationDeadlineService deadlineService;

    public ExpenseAllocationIntakeService(
            AllocationRepository allocationRepository,
            ReviewRepository reviewRepository,
            InboxEventRepository inboxEventRepository,
            ProcessedRequestRepository processedRequestRepository,
            BudgetAuditPublisher auditPublisher,
            ExpenseAllocationOutboxPublisher expenseOutboxPublisher,
            AllocationDeadlineService deadlineService
    ) {
        this.allocationRepository = allocationRepository;
        this.reviewRepository = reviewRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.processedRequestRepository = processedRequestRepository;
        this.auditPublisher = auditPublisher;
        this.expenseOutboxPublisher = expenseOutboxPublisher;
        this.deadlineService = deadlineService;
    }

    @Transactional
    public void handleSpendingUpdate(ExpenseSpendingUpdateEvent event) {
        validateSpendingEvent(event);
        if (inboxEventRepository.existsById(event.eventId())) {
            return;
        }
        recordInboxEvent(event.eventId());

        Allocation allocation = findAndLockAllocation(event.requestId(), event.allocationId(), event.employeeId());
        Instant now = Instant.now();
        deadlineService.expireIfDue(allocation, now);
        String budgetCurrency = allocation.getCategory().getBudget().getCurrency();
        String invalidReason = !budgetCurrency.equals(event.currency())
                ? "Reported spending currency must match the budget currency."
                : spendingUpdateRejection(allocation, event.amountSpent(), now);
        if (invalidReason != null) {
            String reasonCode = "INVALID_SPENDING_UPDATE";
            expenseOutboxPublisher.publishSpendingUpdateRejected(allocation, event.eventId(), event.amountSpent(),
                    reasonCode, invalidReason, event.correlationId(), now);
            publishAllocationAudit("ALLOCATION_SPENDING_UPDATE_REJECTED", allocation, event.employeeId(),
                    BudgetRole.EMPLOYEE, now, event.correlationId(), Map.of("reason", invalidReason));
            return;
        }

        BigDecimal previousAmount = allocation.getAmountSpent();
        if (previousAmount.compareTo(event.amountSpent()) != 0) {
            allocation.setAmountSpent(event.amountSpent());
            allocation.setUpdatedAt(now);
            publishAllocationAudit("ALLOCATION_SPENDING_UPDATED", allocation, event.employeeId(),
                    BudgetRole.EMPLOYEE, now, event.correlationId(), Map.of(
                            "previousAmountSpent", previousAmount.toPlainString(),
                            "amountSpent", event.amountSpent().toPlainString()
                    ));
        }
    }

    @Transactional
    public void handleFinalAmountSubmission(ExpenseFinalAmountSubmittedEvent event) {
        validateFinalAmountEvent(event);
        if (inboxEventRepository.existsById(event.eventId())) {
            return;
        }
        recordInboxEvent(event.eventId());
        if (processedRequestRepository.existsById(event.submissionId())) {
            return;
        }
        recordProcessedSubmission(event.submissionId());

        Allocation allocation = findAndLockAllocation(event.requestId(), event.allocationId(), event.employeeId());
        Instant now = Instant.now();
        deadlineService.expireIfDue(allocation, now);

        String budgetCurrency = allocation.getCategory().getBudget().getCurrency();
        String invalidReason = !budgetCurrency.equals(event.currency())
                ? "Final spending currency must match the budget currency."
                : finalAmountRejection(allocation, event.finalAmount(), event.occurredAt(), now);
        if (invalidReason != null) {
            expenseOutboxPublisher.publishFinalAmountRejected(allocation, event.submissionId(), event.finalAmount(),
                    "FINAL_AMOUNT_NOT_ACCEPTED", invalidReason, event.correlationId(), now);
            publishAllocationAudit("FINAL_SPENDING_SUBMISSION_REJECTED", allocation, event.employeeId(),
                    BudgetRole.EMPLOYEE, now, event.correlationId(), Map.of("reason", invalidReason));
            return;
        }

        BigDecimal previousAmount = allocation.getAmountSpent();
        if (previousAmount.compareTo(event.finalAmount()) != 0) {
            allocation.setAmountSpent(event.finalAmount());
            allocation.setUpdatedAt(now);
            publishAllocationAudit("ALLOCATION_SPENDING_UPDATED", allocation, event.employeeId(),
                    BudgetRole.EMPLOYEE, now, event.correlationId(), Map.of(
                            "previousAmountSpent", previousAmount.toPlainString(),
                            "amountSpent", event.finalAmount().toPlainString(),
                            "source", "FINAL_AMOUNT_SUBMISSION"
                    ));
        }

        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(event.submissionId());
        review.setOriginalRequestId(event.requestId());
        review.setProjectId(allocation.getCategory().getBudget().getProjectId());
        review.setEmployeeId(allocation.getEmployeeId());
        review.setBudget(allocation.getCategory().getBudget());
        review.setCategory(allocation.getCategory());
        review.setAllocation(allocation);
        review.setType(ReviewType.FINAL_SPENDING);
        review.setRequestedAmount(event.finalAmount());
        review.setCreatedAt(now);
        reviewRepository.save(review);
        publishAllocationAudit("FINAL_SPENDING_SUBMITTED", allocation, event.employeeId(), BudgetRole.EMPLOYEE,
                now, event.correlationId(), Map.of(
                        "reviewId", review.getId().toString(),
                        "submissionId", event.submissionId().toString(),
                        "finalAmount", event.finalAmount().toPlainString()
                ));
    }

    @Transactional
    public void handleAdditionalFundingRequest(ExpenseAdditionalFundingRequestedEvent event) {
        validateAdditionalFundingEvent(event);
        if (inboxEventRepository.existsById(event.eventId())) {
            return;
        }
        recordInboxEvent(event.eventId());
        if (processedRequestRepository.existsById(event.fundingRequestId())) {
            return;
        }
        recordProcessedSubmission(event.fundingRequestId());

        Allocation allocation = findAndLockAllocation(event.requestId(), event.allocationId(), event.employeeId());
        Instant now = Instant.now();
        deadlineService.expireIfDue(allocation, now);

        String invalidReason = additionalFundingRejection(allocation, event, now);
        if (invalidReason != null) {
            expenseOutboxPublisher.publishAdditionalFundingRejected(allocation, event.fundingRequestId(),
                    event.additionalAmount(), "ADDITIONAL_FUNDING_NOT_ACCEPTED", invalidReason,
                    event.correlationId(), now);
            publishAllocationAudit("ADDITIONAL_FUNDING_REQUEST_REJECTED", allocation, event.employeeId(),
                    BudgetRole.EMPLOYEE, now, event.correlationId(), Map.of(
                            "fundingRequestId", event.fundingRequestId().toString(),
                            "additionalAmount", event.additionalAmount().toPlainString(),
                            "reason", invalidReason
                    ));
            return;
        }

        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(event.fundingRequestId());
        review.setOriginalRequestId(allocation.getOriginalRequestId());
        review.setProjectId(allocation.getCategory().getBudget().getProjectId());
        review.setEmployeeId(allocation.getEmployeeId());
        review.setBudget(allocation.getCategory().getBudget());
        review.setCategory(allocation.getCategory());
        review.setAllocation(allocation);
        review.setType(ReviewType.ADDITIONAL_FUNDING);
        review.setRequestedAmount(event.additionalAmount());
        review.setCreatedAt(event.occurredAt());
        reviewRepository.save(review);
        allocation.setStatus(AllocationStatus.AWAITING_MANAGER_REVIEW);
        allocation.setUpdatedAt(now);
        publishAllocationAudit("ADDITIONAL_FUNDING_SUBMITTED", allocation, event.employeeId(),
                BudgetRole.EMPLOYEE, now, event.correlationId(), Map.of(
                        "reviewId", review.getId().toString(),
                        "fundingRequestId", event.fundingRequestId().toString(),
                        "additionalAmount", event.additionalAmount().toPlainString(),
                        "approvedAmount", allocation.getApprovedAmount().toPlainString(),
                        "deadline", allocation.getDeadline().toString()
                ));
    }

    private String spendingUpdateRejection(Allocation allocation, BigDecimal amountSpent, Instant now) {
        if (amountSpent.signum() < 0 || amountSpent.compareTo(allocation.getApprovedAmount()) > 0
                || !CurrencyPrecision.isValid(allocation.getCategory().getBudget().getCurrency(), amountSpent)) {
            return "Reported spending must be between zero and the approved allocation and use the budget currency precision.";
        }
        boolean fundingReviewPending = reviewRepository.existsByAllocation_IdAndType(
                allocation.getId(), ReviewType.ADDITIONAL_FUNDING);
        boolean acceptsSpending = allocation.getStatus() == AllocationStatus.ACTIVE
                || (allocation.getStatus() == AllocationStatus.AWAITING_MANAGER_REVIEW && fundingReviewPending);
        if (!acceptsSpending || !allocation.getDeadline().isAfter(now)) {
            return "The allocation is no longer accepting regular spending updates.";
        }
        if (reviewRepository.existsByAllocation_IdAndType(allocation.getId(), ReviewType.FINAL_SPENDING)) {
            return "A final spending amount is already awaiting manager review.";
        }
        return null;
    }

    private String finalAmountRejection(Allocation allocation, BigDecimal amount, Instant occurredAt, Instant now) {
        if (amount.signum() < 0 || amount.compareTo(allocation.getApprovedAmount()) > 0
                || !CurrencyPrecision.isValid(allocation.getCategory().getBudget().getCurrency(), amount)) {
            return "Final spending must be between zero and the approved allocation and use the budget currency precision.";
        }
        Instant notBefore = allocation.getFinalSubmissionNotBefore();
        if (notBefore != null && (now.isBefore(notBefore) || occurredAt.isBefore(notBefore))) {
            return "A replacement final amount can only be submitted after the extended allocation deadline.";
        }
        boolean fundingReviewPending = reviewRepository.existsByAllocation_IdAndType(
                allocation.getId(), ReviewType.ADDITIONAL_FUNDING);
        boolean acceptsFinalAmount = allocation.getStatus() == AllocationStatus.ACTIVE
                || allocation.getStatus() == AllocationStatus.AWAITING_FINAL_AMOUNT
                || (allocation.getStatus() == AllocationStatus.AWAITING_MANAGER_REVIEW && fundingReviewPending);
        if (!acceptsFinalAmount) {
            return "The allocation is not accepting a final spending amount.";
        }
        if (reviewRepository.existsByAllocation_IdAndType(allocation.getId(), ReviewType.FINAL_SPENDING)) {
            return "A final spending amount is already awaiting manager review.";
        }
        return null;
    }

    private String additionalFundingRejection(
            Allocation allocation, ExpenseAdditionalFundingRequestedEvent event, Instant now
    ) {
        if (event.additionalAmount().signum() <= 0
                || !CurrencyPrecision.isValid(allocation.getCategory().getBudget().getCurrency(), event.additionalAmount())) {
            return "The requested increase must be positive and use the budget currency precision.";
        }
        if (event.occurredAt().isAfter(now)) {
            return "The funding request timestamp cannot be in the future.";
        }
        if (!event.occurredAt().isBefore(allocation.getDeadline())) {
            return "Additional funding must be requested before the allocation deadline.";
        }
        if (allocation.getCompletedAt() != null || allocation.getStatus() == AllocationStatus.CLOSED
                || (allocation.getStatus() != AllocationStatus.ACTIVE
                && allocation.getStatus() != AllocationStatus.AWAITING_FINAL_AMOUNT
                && allocation.getStatus() != AllocationStatus.EXPIRED
                && allocation.getStatus() != AllocationStatus.AWAITING_MANAGER_REVIEW)) {
            return "The allocation is not open for additional funding.";
        }
        if (reviewRepository.existsByAllocation_IdAndType(allocation.getId(), ReviewType.ADDITIONAL_FUNDING)) {
            return "An additional-funding request is already awaiting manager review.";
        }
        if (allocation.getCategory().isArchived()) {
            return "An archived category cannot receive additional funding.";
        }
        return null;
    }

    private Allocation findAndLockAllocation(UUID requestId, UUID allocationId, UUID employeeId) {
        Allocation allocation = allocationRepository.lockByOriginalRequestId(requestId)
                .orElseThrow(() -> new BudgetException(BudgetException.Code.ALLOCATION_NOT_FOUND,
                        "Allocation not found for original request " + requestId));
        if (!allocation.getId().equals(allocationId) || !allocation.getEmployeeId().equals(employeeId)) {
            throw new IllegalArgumentException("Allocation event identity does not match the stored allocation");
        }
        return allocation;
    }

    private void recordInboxEvent(UUID eventId) {
        InboxEvent inboxEvent = new InboxEvent();
        inboxEvent.setEventId(eventId);
        inboxEvent.setReceivedAt(Instant.now());
        inboxEventRepository.save(inboxEvent);
    }

    private void recordProcessedSubmission(UUID submissionId) {
        ProcessedRequest processedRequest = new ProcessedRequest();
        processedRequest.setRequestId(submissionId);
        processedRequest.setProcessedAt(Instant.now());
        processedRequestRepository.save(processedRequest);
    }

    private void publishAllocationAudit(
            String action, Allocation allocation, UUID actorId, BudgetRole role,
            Instant occurredAt, UUID correlationId, Map<String, String> details
    ) {
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(), "ALLOCATION", allocation.getId().toString(), action,
                allocation.getCategory().getBudget().getProjectId(), actorId, role,
                occurredAt, correlationId, details
        ));
    }

    private static void validateSpendingEvent(ExpenseSpendingUpdateEvent event) {
        if (event == null || !SPENDING_UPDATE_EVENT_TYPE.equals(event.eventType()) || event.eventVersion() != 1
                || event.eventId() == null || event.requestId() == null || event.allocationId() == null
                || event.employeeId() == null || event.amountSpent() == null || event.currency() == null
                || !event.currency().matches("[A-Z]{3}") || event.correlationId() == null
                || event.occurredAt() == null) {
            throw new IllegalArgumentException("Spending update event is missing required version-1 fields");
        }
    }

    private static void validateFinalAmountEvent(ExpenseFinalAmountSubmittedEvent event) {
        if (event == null || !FINAL_AMOUNT_SUBMITTED_EVENT_TYPE.equals(event.eventType()) || event.eventVersion() != 1
                || event.eventId() == null || event.requestId() == null || event.submissionId() == null
                || event.allocationId() == null || event.employeeId() == null || event.finalAmount() == null
                || event.currency() == null || !event.currency().matches("[A-Z]{3}")
                || event.correlationId() == null || event.occurredAt() == null) {
            throw new IllegalArgumentException("Final amount event is missing required version-1 fields");
        }
    }

    private static void validateAdditionalFundingEvent(ExpenseAdditionalFundingRequestedEvent event) {
        if (event == null || !ADDITIONAL_FUNDING_REQUESTED_EVENT_TYPE.equals(event.eventType())
                || event.eventVersion() != 1 || event.eventId() == null || event.requestId() == null
                || event.fundingRequestId() == null || event.fundingRequestId().equals(event.requestId())
                || event.allocationId() == null || event.employeeId() == null || event.additionalAmount() == null
                || event.occurredAt() == null) {
            throw new IllegalArgumentException("Additional-funding event is missing required version-1 fields");
        }
    }
}
