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
import mahmoudrihem.budget.decisionservice.expense.ExpenseAdditionalFundingRequestedEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationIntakeService;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationOutboxPublisher;
import mahmoudrihem.budget.decisionservice.expense.ExpenseFinalAmountSubmittedEvent;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.AdditionalFundingReviewService;
import mahmoudrihem.budget.decisionservice.service.AllocationDeadlineService;
import mahmoudrihem.budget.decisionservice.service.BudgetException;
import mahmoudrihem.budget.decisionservice.service.ReviewService;
import mahmoudrihem.budget.decisionservice.service.dto.AdditionalFundingReviewView;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveAdditionalFundingRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.allocation-consumer-enabled=false",
        "decision-service.allocation.deadline.enabled=false"
})
class AdditionalFundingLifecycleTests {
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Autowired
    private ExpenseAllocationIntakeService intakeService;

    @Autowired
    private AdditionalFundingReviewService fundingReviewService;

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

    @Test
    void approvingFundingIncreasesLimitAndInvalidatesPreviouslySubmittedFinalAmount() {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "500.00", "1000.00");
        ExpenseFinalAmountSubmittedEvent finalAmount = finalSubmission(allocation, "400.00");
        intakeService.handleFinalAmountSubmission(finalAmount);
        Review finalReview = reviewRepository.findByRequestId(finalAmount.submissionId()).orElseThrow();
        ExpenseAdditionalFundingRequestedEvent request = fundingRequest(allocation, "200.00", Instant.now());
        intakeService.handleAdditionalFundingRequest(request);

        List<AdditionalFundingReviewView> pending = fundingReviewService.listPending(manager(allocation));
        assertEquals(1, pending.size());
        assertEquals(request.fundingRequestId(), pending.getFirst().fundingRequestId());
        assertEquals(allocation.getId(), fundingReviewService.getPending(pending.getFirst().reviewId(), manager(allocation)).allocationId());
        Review fundingReview = reviewRepository.findByRequestId(request.fundingRequestId()).orElseThrow();
        Instant extendedDeadline = allocation.getDeadline().plusSeconds(3600);

        var result = fundingReviewService.approve(fundingReview.getId(),
                new ApproveAdditionalFundingRequest(extendedDeadline), manager(allocation));

        Allocation updated = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("700.00").compareTo(updated.getApprovedAmount()));
        assertEquals(extendedDeadline, updated.getDeadline());
        assertEquals(extendedDeadline, updated.getFinalSubmissionNotBefore());
        assertEquals(AllocationStatus.ACTIVE, updated.getStatus());
        assertNull(reviewRepository.findByRequestId(finalAmount.submissionId()).orElse(null));
        assertNull(reviewRepository.findByRequestId(request.fundingRequestId()).orElse(null));
        assertEquals(finalAmount.submissionId(), result.invalidatedFinalSubmissionId());
        assertTrue(hasExpenseEvent(ExpenseAllocationOutboxPublisher.ADDITIONAL_FUNDING_APPROVED_EVENT_TYPE,
                allocation.getOriginalRequestId()));
        assertTrue(outboxEventRepository.findAll().stream().anyMatch(event ->
                hasPayloadId(event, ExpenseAllocationOutboxPublisher.ADDITIONAL_FUNDING_APPROVED_EVENT_TYPE,
                        "invalidatedFinalSubmissionId", finalAmount.submissionId())));
        assertTrue(hasAuditAction("ADDITIONAL_FUNDING_APPROVED", fundingReview.getId().toString()));
        assertTrue(hasAuditAction("FINAL_SPENDING_REVIEW_INVALIDATED_BY_ADDITIONAL_FUNDING",
                finalReview.getId().toString()));

        ExpenseFinalAmountSubmittedEvent tooEarly = finalSubmission(updated, "450.00");
        intakeService.handleFinalAmountSubmission(tooEarly);
        assertNull(reviewRepository.findByRequestId(tooEarly.submissionId()).orElse(null));
        assertTrue(hasExpenseEvent(ExpenseAllocationOutboxPublisher.FINAL_AMOUNT_REJECTED_EVENT_TYPE,
                allocation.getOriginalRequestId()));

        Instant elapsedDeadline = Instant.now().minusSeconds(1);
        updated.setDeadline(elapsedDeadline);
        updated.setFinalSubmissionNotBefore(elapsedDeadline);
        allocationRepository.saveAndFlush(updated);
        ExpenseFinalAmountSubmittedEvent afterExtendedDeadline = finalSubmission(updated, "450.00");
        intakeService.handleFinalAmountSubmission(afterExtendedDeadline);
        assertTrue(reviewRepository.findByRequestId(afterExtendedDeadline.submissionId()).isPresent());
    }

    @Test
    void insufficientCapacityLeavesFundingReviewPending() {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "900.00", "1000.00");
        ExpenseAdditionalFundingRequestedEvent request = fundingRequest(allocation, "101.00", Instant.now());
        intakeService.handleAdditionalFundingRequest(request);
        Review review = reviewRepository.findByRequestId(request.fundingRequestId()).orElseThrow();

        BudgetException exception = assertThrows(BudgetException.class, () -> fundingReviewService.approve(
                review.getId(), new ApproveAdditionalFundingRequest(Instant.now().plusSeconds(7200)), manager(allocation)));

        assertEquals(BudgetException.Code.CATEGORY_CAPACITY_INSUFFICIENT, exception.getCode());
        assertTrue(reviewRepository.existsById(review.getId()));
        assertEquals(AllocationStatus.AWAITING_MANAGER_REVIEW,
                allocationRepository.findById(allocation.getId()).orElseThrow().getStatus());
    }

    @Test
    void expiryPromptIsSentOnceWhileFundingReviewKeepsManagerReviewStatus() {
        Instant deadline = Instant.now().plusSeconds(60);
        Allocation allocation = createAllocation(deadline, "500.00", "1000.00");
        ExpenseAdditionalFundingRequestedEvent request = fundingRequest(allocation, "100.00", Instant.now());
        intakeService.handleAdditionalFundingRequest(request);

        deadlineService.expireDueAllocations(deadline.plusSeconds(1));
        deadlineService.expireDueAllocations(deadline.plusSeconds(2));

        Allocation pending = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(AllocationStatus.AWAITING_MANAGER_REVIEW, pending.getStatus());
        assertNotNull(pending.getExpiryNotifiedAt());
        assertEquals(1, countExpenseEvents(ExpenseAllocationOutboxPublisher.ALLOCATION_EXPIRED_EVENT_TYPE,
                allocation.getOriginalRequestId()));

        Review review = reviewRepository.findByRequestId(request.fundingRequestId()).orElseThrow();
        Instant extendedDeadline = deadline.plusSeconds(3600);
        fundingReviewService.approve(review.getId(), new ApproveAdditionalFundingRequest(extendedDeadline), manager(allocation));

        assertNull(allocationRepository.findById(allocation.getId()).orElseThrow().getExpiryNotifiedAt());
    }

    @Test
    void delayedOnTimeFundingCanBeReviewedAfterExpiryAndMustBeDecidedBeforeClosing() {
        Instant deadline = Instant.now().minusSeconds(30);
        Allocation allocation = createAllocation(deadline, "500.00", "1000.00");
        deadlineService.expireDueAllocations(Instant.now());
        assertEquals(AllocationStatus.AWAITING_FINAL_AMOUNT,
                allocationRepository.findById(allocation.getId()).orElseThrow().getStatus());

        ExpenseAdditionalFundingRequestedEvent funding = fundingRequest(
                allocation, "200.00", allocation.getDeadline().minusSeconds(5));
        intakeService.handleAdditionalFundingRequest(funding);
        ExpenseFinalAmountSubmittedEvent finalAmount = finalSubmission(allocation, "300.00");
        intakeService.handleFinalAmountSubmission(finalAmount);
        Review fundingReview = reviewRepository.findByRequestId(funding.fundingRequestId()).orElseThrow();
        Review finalReview = reviewRepository.findByRequestId(finalAmount.submissionId()).orElseThrow();

        assertEquals(AllocationStatus.AWAITING_MANAGER_REVIEW,
                allocationRepository.findById(allocation.getId()).orElseThrow().getStatus());
        assertThrows(BudgetException.class, () -> reviewService.approveFinalSpending(
                finalReview.getId(), manager(allocation)));
        assertTrue(hasExpenseEvent(ExpenseAllocationOutboxPublisher.ALLOCATION_EXPIRED_EVENT_TYPE,
                allocation.getOriginalRequestId()));
        assertEquals(1, countExpenseEvents(ExpenseAllocationOutboxPublisher.ALLOCATION_EXPIRED_EVENT_TYPE,
                allocation.getOriginalRequestId()));

        fundingReviewService.reject(fundingReview.getId(), new RejectReviewRequest("Denied increase"), manager(allocation));
        Allocation afterFundingRejection = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(AllocationStatus.EXPIRED, afterFundingRejection.getStatus());
        assertTrue(reviewRepository.existsById(finalReview.getId()));

        reviewService.approveFinalSpending(finalReview.getId(), manager(allocation));
        Allocation completed = allocationRepository.findById(allocation.getId()).orElseThrow();
        assertEquals(AllocationStatus.EXPIRED, completed.getStatus());
        assertNotNull(completed.getCompletedAt());
    }

    @Test
    void onlyOneFundingRequestCanWaitAndRejectedRequestResumesActiveAllocation() {
        Allocation allocation = createAllocation(Instant.now().plusSeconds(3600), "500.00", "1000.00");
        ExpenseAdditionalFundingRequestedEvent first = fundingRequest(allocation, "100.00", Instant.now());
        intakeService.handleAdditionalFundingRequest(first);
        Review review = reviewRepository.findByRequestId(first.fundingRequestId()).orElseThrow();

        ExpenseAdditionalFundingRequestedEvent second = fundingRequest(allocation, "50.00", Instant.now());
        intakeService.handleAdditionalFundingRequest(second);
        ExpenseAdditionalFundingRequestedEvent repeatedBusinessRequest = new ExpenseAdditionalFundingRequestedEvent(
                UUID.randomUUID(), ExpenseAllocationIntakeService.ADDITIONAL_FUNDING_REQUESTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), first.fundingRequestId(), allocation.getId(), allocation.getEmployeeId(),
                new BigDecimal("100.00"), UUID.randomUUID(), Instant.now());
        intakeService.handleAdditionalFundingRequest(repeatedBusinessRequest);

        assertTrue(reviewRepository.existsById(review.getId()));
        assertNull(reviewRepository.findByRequestId(second.fundingRequestId()).orElse(null));
        assertTrue(hasExpenseEvent(ExpenseAllocationOutboxPublisher.ADDITIONAL_FUNDING_REJECTED_EVENT_TYPE,
                allocation.getOriginalRequestId()));
        assertThrows(BudgetException.class, () -> fundingReviewService.reject(review.getId(),
                new RejectReviewRequest("Denied"), new BudgetAccessContext(allocation.getEmployeeId(),
                        BudgetRole.PROJECT_MANAGER, Set.of(allocation.getCategory().getBudget().getProjectId()), null)));

        fundingReviewService.reject(review.getId(), new RejectReviewRequest("Denied increase"), manager(allocation));

        assertEquals(AllocationStatus.ACTIVE, allocationRepository.findById(allocation.getId()).orElseThrow().getStatus());
        assertFalseReviewRemoved(review.getId());
    }

    private Allocation createAllocation(Instant deadline, String amount, String categoryLimit) {
        Instant now = Instant.now();
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(UUID.randomUUID());
        budget.setCurrency("USD");
        budget.setTotalAmount(new BigDecimal("10000.00"));
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);
        budgetRepository.save(budget);

        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budget);
        category.setName("Funding " + UUID.randomUUID());
        category.setLimitAmount(new BigDecimal(categoryLimit));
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
        allocation.setDeadline(deadline.truncatedTo(ChronoUnit.MICROS));
        allocation.setCreatedAt(now);
        allocation.setUpdatedAt(now);
        return allocationRepository.saveAndFlush(allocation);
    }

    private static ExpenseAdditionalFundingRequestedEvent fundingRequest(
            Allocation allocation, String amount, Instant occurredAt
    ) {
        return new ExpenseAdditionalFundingRequestedEvent(UUID.randomUUID(),
                ExpenseAllocationIntakeService.ADDITIONAL_FUNDING_REQUESTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), UUID.randomUUID(), allocation.getId(), allocation.getEmployeeId(),
                new BigDecimal(amount), UUID.randomUUID(), occurredAt);
    }

    private static ExpenseFinalAmountSubmittedEvent finalSubmission(Allocation allocation, String amount) {
        return new ExpenseFinalAmountSubmittedEvent(UUID.randomUUID(),
                ExpenseAllocationIntakeService.FINAL_AMOUNT_SUBMITTED_EVENT_TYPE, 1,
                allocation.getOriginalRequestId(), UUID.randomUUID(), allocation.getId(),
                allocation.getEmployeeId(), new BigDecimal(amount), "USD",
                UUID.randomUUID(), Instant.now());
    }

    private static BudgetAccessContext manager(Allocation allocation) {
        return new BudgetAccessContext(UUID.randomUUID(), BudgetRole.PROJECT_MANAGER,
                Set.of(allocation.getCategory().getBudget().getProjectId()), UUID.randomUUID());
    }

    private boolean hasExpenseEvent(String eventType, UUID requestId) {
        return countExpenseEvents(eventType, requestId) > 0;
    }

    private long countExpenseEvents(String eventType, UUID requestId) {
        return outboxEventRepository.findAll().stream()
                .filter(event -> eventType.equals(event.getEventType()) && requestId.equals(event.getAggregateId()))
                .count();
    }

    private boolean hasPayloadId(OutboxEvent event, String eventType, String field, UUID value) {
        if (!eventType.equals(event.getEventType())) {
            return false;
        }
        try {
            return value.toString().equals(objectMapper.readTree(event.getPayload()).path(field).asText());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private boolean hasAuditAction(String action, String entityId) {
        return outboxEventRepository.findAll().stream().anyMatch(event -> {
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
        });
    }

    private void assertFalseReviewRemoved(UUID reviewId) {
        assertTrue(reviewRepository.findById(reviewId).isEmpty());
    }
}