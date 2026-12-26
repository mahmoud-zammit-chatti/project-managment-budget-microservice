package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationIntakeService;
import mahmoudrihem.budget.decisionservice.expense.ExpenseFinalAmountSubmittedEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSpendingUpdateEvent;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.AllocationDeadlineService;
import mahmoudrihem.budget.decisionservice.service.ReviewService;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.FinalSpendingDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.FinalSpendingReviewView;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.allocation-consumer-enabled=false",
        "decision-service.allocation.deadline.enabled=false"
})
class AllocationLifecycleTests {
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Autowired
    private ExpenseAllocationIntakeService intakeService;

    @Autowired
    private AllocationDeadlineService deadlineService;

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private AllocationRepository allocationRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void employeeSpendingUpdatesAllowDownwardCorrectionsAndAreEventIdempotent() throws Exception {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "1000.00");
        UUID correlationId = UUID.randomUUID();
        ExpenseSpendingUpdateEvent first = spendingUpdate(allocation, "450.00", correlationId);
        ExpenseSpendingUpdateEvent correction = spendingUpdate(allocation, "325.00", correlationId);

        intakeService.handleSpendingUpdate(first);
        intakeService.handleSpendingUpdate(correction);
        intakeService.handleSpendingUpdate(correction);

        Allocation updated = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("325.00").compareTo(updated.getAmountSpent()));
        assertEquals(2, countAuditActions("ALLOCATION_SPENDING_UPDATED", allocation.getId().toString()));
    }

    @Test
    void finalAmountRejectionAllowsResubmissionAndApprovalClosesEarlyWithResidualRelease() throws Exception {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "1000.00");
        ExpenseFinalAmountSubmittedEvent first = finalSubmission(allocation, "750.00");
        intakeService.handleFinalAmountSubmission(first);
        Review firstReview = reviewRepository.findByRequestId(first.submissionId()).orElseThrow();
        assertEquals(allocation.getCategory().getBudget().getProjectId(), firstReview.getProjectId());
        FinalSpendingReviewView view = reviewService.getPendingFinalSpendingReview(firstReview.getId(), manager(firstReview.getProjectId()));
        assertEquals(0, new BigDecimal("750.00").compareTo(view.requestedFinalAmount()));

        FinalSpendingDecisionView rejected = reviewService.rejectFinalSpending(firstReview.getId(),
                new RejectReviewRequest("Please correct the receipt total"), manager(allocation));
        assertEquals("REJECTED", rejected.outcome());
        assertTrue(reviewRepository.findById(firstReview.getId()).isEmpty());
        assertEquals(AllocationStatus.ACTIVE, allocationRepository.findById(allocation.getId()).orElseThrow().getStatus());

        ExpenseFinalAmountSubmittedEvent corrected = finalSubmission(allocation, "700.00");
        intakeService.handleFinalAmountSubmission(corrected);
        Review correctedReview = reviewRepository.findByRequestId(corrected.submissionId()).orElseThrow();
        FinalSpendingDecisionView approved = reviewService.approveFinalSpending(correctedReview.getId(), manager(allocation));

        Allocation closed = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals("APPROVED", approved.outcome());
        assertEquals(AllocationStatus.CLOSED, closed.getStatus());
        assertEquals(0, new BigDecimal("700.00").compareTo(closed.getFinalSpentAmount()));
        assertEquals(0, new BigDecimal("300.00").compareTo(approved.releasedAmount()));
        assertNotNull(closed.getCompletedAt());
        assertTrue(reviewRepository.findById(correctedReview.getId()).isEmpty());
        assertTrue(hasExpenseEvent("expense.allocation.final-amount.approved.v1", allocation.getOriginalRequestId()));
        assertTrue(hasAuditAction("FINAL_SPENDING_REJECTED", firstReview.getId().toString()));
        assertTrue(hasAuditAction("FINAL_SPENDING_APPROVED", correctedReview.getId().toString()));
    }

    @Test
    void secondFinalSubmissionWhileOneIsPendingIsRejectedWithoutReplacingTheReview() throws Exception {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "1000.00");
        ExpenseFinalAmountSubmittedEvent first = finalSubmission(allocation, "750.00");
        intakeService.handleFinalAmountSubmission(first);
        Review pendingReview = reviewRepository.findByRequestId(first.submissionId()).orElseThrow();
        ExpenseFinalAmountSubmittedEvent second = finalSubmission(allocation, "700.00");

        intakeService.handleFinalAmountSubmission(second);

        assertTrue(reviewRepository.findById(pendingReview.getId()).isPresent());
        assertTrue(reviewRepository.existsByAllocation_IdAndType(allocation.getId(), ReviewType.FINAL_SPENDING));
        assertTrue(reviewRepository.findByRequestId(second.submissionId()).isEmpty());
        assertEquals(0, new BigDecimal("750.00").compareTo(
                allocationRepository.findById(allocation.getId()).orElseThrow().getAmountSpent()));
        assertTrue(outboxEventRepository.findAll().stream().anyMatch(event -> {
            if (!"expense.allocation.final-amount.rejected.v1".equals(event.getEventType())) {
                return false;
            }
            try {
                return second.submissionId().toString().equals(
                        objectMapper.readTree(event.getPayload()).path("submissionId").asText());
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }));
    }

    @Test
    @Transactional
    void outboxQueryUsesDatabaseSequenceForCrossTypeEventOrdering() {
        UUID aggregateId = UUID.randomUUID();
        OutboxEvent first = pendingEvent(aggregateId, "decision.outbox.ordering-test.first.v1");
        OutboxEvent second = pendingEvent(aggregateId, "decision.outbox.ordering-test.second.v1");
        second.setAggregateId(UUID.randomUUID());
        outboxEventRepository.saveAndFlush(first);
        outboxEventRepository.saveAndFlush(second);
        entityManager.clear();

        List<OutboxEvent> ordered = outboxEventRepository.lockUnpublishedByEventTypes(
                List.of(first.getEventType(), second.getEventType()), Instant.now(), PageRequest.of(0, 10));

        assertEquals(List.of(first.getId(), second.getId()), ordered.stream().map(OutboxEvent::getId).toList());
        assertTrue(ordered.get(0).getOutboxSequence() < ordered.get(1).getOutboxSequence());
    }

    @Test
    void dueAllocationPromptsForFinalAmountAndApprovalAfterDeadlineKeepsExpiredStatus() throws Exception {
        Allocation allocation = createAllocation(Instant.now().minusSeconds(10), "1000.00");

        assertTrue(deadlineService.expireDueAllocations(Instant.now()) >= 1);
        Allocation expired = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(AllocationStatus.AWAITING_FINAL_AMOUNT, expired.getStatus());
        assertTrue(hasExpenseEvent("expense.allocation.expired.v1", allocation.getOriginalRequestId()));
        assertTrue(hasAuditAction("ALLOCATION_EXPIRED", allocation.getId().toString()));

        ExpenseFinalAmountSubmittedEvent finalAmount = finalSubmission(allocation, "0.00");
        intakeService.handleFinalAmountSubmission(finalAmount);
        Review review = reviewRepository.findByRequestId(finalAmount.submissionId()).orElseThrow();
        FinalSpendingDecisionView decision = reviewService.approveFinalSpending(review.getId(), manager(allocation));

        Allocation completed = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(AllocationStatus.EXPIRED, completed.getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(completed.getFinalSpentAmount()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(decision.releasedAmount()));
        assertNotNull(completed.getCompletedAt());
    }

    @Test
    void finalAmountOverApprovedLimitIsRejectedWithoutOpeningManagerReview() throws Exception {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "100.00");
        ExpenseFinalAmountSubmittedEvent invalid = finalSubmission(allocation, "100.01");

        intakeService.handleFinalAmountSubmission(invalid);

        assertTrue(reviewRepository.findByRequestId(invalid.submissionId()).isEmpty());
        assertTrue(hasExpenseEvent("expense.allocation.final-amount.rejected.v1", allocation.getOriginalRequestId()),
                outboxEventRepository.findAll().stream()
                        .map(event -> event.getEventType() + ":" + event.getAggregateId())
                        .toList().toString());
        assertTrue(hasAuditAction("FINAL_SPENDING_SUBMISSION_REJECTED", allocation.getId().toString()));
        assertEquals(0, new BigDecimal("0.00").compareTo(
                allocationRepository.findById(allocation.getId()).orElseThrow().getAmountSpent()));
    }

    @Test
    void managerCannotApproveOwnFinalSpending() throws Exception {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "100.00");
        ExpenseFinalAmountSubmittedEvent event = finalSubmission(allocation, "50.00");
        intakeService.handleFinalAmountSubmission(event);
        Review review = reviewRepository.findByRequestId(event.submissionId()).orElseThrow();
        BudgetAccessContext owner = new BudgetAccessContext(allocation.getEmployeeId(), BudgetRole.PROJECT_MANAGER,
                Set.of(allocation.getCategory().getBudget().getProjectId()), UUID.randomUUID());

        var exception = org.junit.jupiter.api.Assertions.assertThrows(
                mahmoudrihem.budget.decisionservice.service.BudgetException.class,
                () -> reviewService.approveFinalSpending(review.getId(), owner));
        assertEquals(mahmoudrihem.budget.decisionservice.service.BudgetException.Code.SELF_APPROVAL, exception.getCode(),
                "Unexpected manager decision error: " + exception.getMessage());
        assertNotNull(reviewRepository.findById(review.getId()).orElse(null));
        assertNull(allocationRepository.findById(allocation.getId()).orElseThrow().getCompletedAt());
    }

    private Allocation createAllocation(Instant deadline, String amount) {
        UUID projectId = UUID.randomUUID();
        Instant now = Instant.now();
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(projectId);
        budget.setCurrency("USD");
        budget.setTotalAmount(new BigDecimal("10000.00"));
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);
        budgetRepository.save(budget);

        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budget);
        category.setName("Lifecycle " + UUID.randomUUID());
        category.setLimitAmount(new BigDecimal("1000.00"));
        category.setArchived(false);
        category.setCreatedAt(now);
        category.setUpdatedAt(now);
        categoryRepository.save(category);

        Allocation allocation = new Allocation();
        allocation.setId(UUID.randomUUID());
        allocation.setOriginalRequestId(UUID.randomUUID());
        allocation.setEmployeeId(UUID.randomUUID());
        allocation.setCategory(category);
        allocation.setApprovedAmount(new BigDecimal(amount));
        allocation.setAmountSpent(BigDecimal.ZERO);
        allocation.setStatus(AllocationStatus.ACTIVE);
        allocation.setDeadline(deadline);
        allocation.setCreatedAt(now);
        allocation.setUpdatedAt(now);
        return allocationRepository.saveAndFlush(allocation);
    }

    private static ExpenseSpendingUpdateEvent spendingUpdate(Allocation allocation, String amount, UUID correlationId) {
        return new ExpenseSpendingUpdateEvent(UUID.randomUUID(), ExpenseAllocationIntakeService.SPENDING_UPDATE_EVENT_TYPE,
                1, allocation.getOriginalRequestId(), allocation.getId(), allocation.getEmployeeId(),
                new BigDecimal(amount), allocation.getCategory().getBudget().getCurrency(), correlationId, Instant.now());
    }

    private static ExpenseFinalAmountSubmittedEvent finalSubmission(Allocation allocation, String amount) {
        return new ExpenseFinalAmountSubmittedEvent(UUID.randomUUID(),
                ExpenseAllocationIntakeService.FINAL_AMOUNT_SUBMITTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), UUID.randomUUID(), allocation.getId(),
                allocation.getEmployeeId(), new BigDecimal(amount), allocation.getCategory().getBudget().getCurrency(),
                UUID.randomUUID(), Instant.now());
    }

    private static OutboxEvent pendingEvent(UUID aggregateId, String eventType) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload("{}");
        event.setCreatedAt(Instant.now());
        return event;
    }

    private static BudgetAccessContext manager(Allocation allocation) {
        return manager(allocation.getCategory().getBudget().getProjectId());
    }

    private static BudgetAccessContext manager(UUID projectId) {
        return new BudgetAccessContext(UUID.randomUUID(), BudgetRole.PROJECT_MANAGER,
                Set.of(projectId), UUID.randomUUID());
    }

    private long countAuditActions(String action, String entityId) throws Exception {
        return outboxEventRepository.findAll().stream().filter(event -> isAuditAction(event, action, entityId)).count();
    }

    private boolean hasAuditAction(String action, String entityId) throws Exception {
        return countAuditActions(action, entityId) > 0;
    }

    private boolean isAuditAction(OutboxEvent event, String action, String entityId) {
        if (!"audit.entity-action.v1".equals(event.getEventType())) {
            return false;
        }
        try {
            JsonNode payload = objectMapper.readTree(event.getPayload());
            return action.equals(payload.path("action").asText())
                    && entityId.equals(payload.path("entityId").asText());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private boolean hasExpenseEvent(String eventType, UUID requestId) {
        return outboxEventRepository.findAll().stream().anyMatch(event ->
                eventType.equals(event.getEventType()) && requestId.equals(event.getAggregateId()));
    }
}