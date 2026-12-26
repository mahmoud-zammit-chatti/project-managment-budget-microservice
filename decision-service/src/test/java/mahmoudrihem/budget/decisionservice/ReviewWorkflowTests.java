package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.ai.AiCategoryClient;
import mahmoudrihem.budget.decisionservice.ai.AiClassificationDispatcher;
import mahmoudrihem.budget.decisionservice.ai.AiClassificationStatus;
import mahmoudrihem.budget.decisionservice.ai.CategoryCandidate;
import mahmoudrihem.budget.decisionservice.ai.CategoryRecommendation;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionIntakeService;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.AiClassificationWorkRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.BudgetException;
import mahmoudrihem.budget.decisionservice.service.ReviewService;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.RejectReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewDecisionView;
import mahmoudrihem.budget.decisionservice.service.dto.ReviewView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "decision-service.ai.grpc.dispatch-enabled=false",
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false"
})
class ReviewWorkflowTests {
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Autowired
    private ExpenseSubmissionIntakeService intakeService;

    @Autowired
    private AiClassificationDispatcher aiClassificationDispatcher;

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private AllocationRepository allocationRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private AiClassificationWorkRepository aiClassificationWorkRepository;

    @MockitoBean
    private AiCategoryClient aiCategoryClient;

    @BeforeEach
    void resetAiClient() {
        reset(aiCategoryClient);
        aiClassificationWorkRepository.deleteAllInBatch();
    }

    @Test
    void intakeStoresOnlyAnAllowedAiRecommendationAndMakesItVisibleToAssignedManagers() {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        Category category = createCategory(budget, "Equipment", "500.00");
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), projectId, "42.50");
        when(aiCategoryClient.recommendCategory(any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(new CategoryRecommendation(category.getId(), 0.91, "test-model", "Matches equipment purchase"));

        intakeService.handle(event);

        Review review = reviewRepository.findByRequestId(event.requestId()).orElseThrow();
        assertNull(review.getSuggestedCategory());
        verify(aiCategoryClient, org.mockito.Mockito.never())
                .recommendCategory(any(), any(), any(), any(), any(), any(), anyList());

        aiClassificationDispatcher.dispatchDueBatch();
        aiClassificationDispatcher.dispatchDueBatch();

        review = reviewRepository.findByRequestId(event.requestId()).orElseThrow();
        assertEquals(category.getId(), review.getSuggestedCategory().getId());
        assertEquals(AiClassificationStatus.COMPLETED,
                aiClassificationWorkRepository.findByRequestId(event.requestId()).orElseThrow().getStatus());
        ReviewView view = reviewService.getPendingReview(review.getId(), manager(projectId));
        assertEquals(category.getId(), view.suggestedCategoryId());
        verify(aiCategoryClient).recommendCategory(eq(event.requestId().toString()), eq(event.requestId()),
                eq(projectId), eq(budget.getId()), eq(event.title()), eq(event.reason()), anyList());
    }

    @Test
    void aiFailureDoesNotPreventReviewAndApprovalAtomicallyCreatesAllocationAndEvents() throws Exception {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        Category category = createCategory(budget, "Equipment", "500.00");
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), projectId, "42.50");
        when(aiCategoryClient.recommendCategory(any(), any(), any(), any(), any(), any(), anyList()))
                .thenThrow(new IllegalStateException("AI service unavailable"));

        intakeService.handle(event);
        verify(aiCategoryClient, org.mockito.Mockito.never())
                .recommendCategory(any(), any(), any(), any(), any(), any(), anyList());
        aiClassificationDispatcher.dispatchDueBatch();
        Review review = reviewRepository.findByRequestId(event.requestId()).orElseThrow();
        assertNull(review.getSuggestedCategory());
        assertEquals(AiClassificationStatus.RETRY,
                aiClassificationWorkRepository.findByRequestId(event.requestId()).orElseThrow().getStatus());

        Instant deadline = Instant.now().plusSeconds(3600);
        ReviewDecisionView decision = reviewService.approve(review.getId(),
                new ApproveReviewRequest(category.getId(), deadline), manager(projectId));

        assertEquals("APPROVED", decision.outcome());
        assertEquals(event.requestId(), decision.requestId());
        assertTrue(reviewRepository.findById(review.getId()).isEmpty());
        Allocation allocation = allocationRepository.findByOriginalRequestId(event.requestId()).orElseThrow();
        assertEquals(AllocationStatus.ACTIVE, allocation.getStatus());
        assertEquals(0, new BigDecimal("42.50").compareTo(allocation.getApprovedAmount()));
        assertTrue(Math.abs(Duration.between(deadline, allocation.getDeadline()).toNanos()) <= 1_000);
        OutboxEvent outcome = outboxEventRepository.findAll().stream()
                .filter(row -> "expense.request.approved.v1".equals(row.getEventType())
                        && event.requestId().equals(row.getAggregateId()))
                .findFirst().orElseThrow();
        JsonNode payload = objectMapper.readTree(outcome.getPayload());
        assertEquals("APPROVED", payload.get("outcome").asText());
        assertEquals(category.getId().toString(), payload.get("categoryId").asText());
        assertEquals(event.requestId(), outcome.getAggregateId());
        assertTrue(hasAuditAction("EXPENSE_REVIEW_APPROVED", review.getId().toString()));
        assertTrue(hasAuditAction("ALLOCATION_CREATED", allocation.getId().toString()));
    }

    @Test
    void aiRetryUsesTheSameIdempotencyKeyAndEventuallyStoresTheRecommendation() {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        Category category = createCategory(budget, "Equipment", "500.00");
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), projectId, "42.50");
        when(aiCategoryClient.recommendCategory(any(), any(), any(), any(), any(), any(), anyList()))
                .thenThrow(new IllegalStateException("AI service temporarily unavailable"))
                .thenReturn(new CategoryRecommendation(category.getId(), 0.91, "test-model", "Matches equipment purchase"));

        intakeService.handle(event);
        aiClassificationDispatcher.dispatchDueBatch();
        var work = aiClassificationWorkRepository.findByRequestId(event.requestId()).orElseThrow();
        assertEquals(AiClassificationStatus.RETRY, work.getStatus());
        work.setNextAttemptAt(Instant.now().minusSeconds(1));
        aiClassificationWorkRepository.saveAndFlush(work);

        aiClassificationDispatcher.dispatchDueBatch();

        work = aiClassificationWorkRepository.findByRequestId(event.requestId()).orElseThrow();
        assertEquals(AiClassificationStatus.COMPLETED, work.getStatus());
        assertEquals(category.getId(), reviewRepository.findByRequestId(event.requestId()).orElseThrow()
                .getSuggestedCategory().getId());
        verify(aiCategoryClient, times(2)).recommendCategory(eq(event.requestId().toString()), eq(event.requestId()),
                eq(projectId), eq(budget.getId()), eq(event.title()), eq(event.reason()), anyList());
    }

    @Test
    void insufficientCapacityLeavesReviewPendingAndCreatesNoDecision() {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        Category category = createCategory(budget, "Equipment", "40.00");
        Review review = createReview(budget, "50.00");

        BudgetException exception = assertThrows(BudgetException.class, () -> reviewService.approve(review.getId(),
                new ApproveReviewRequest(category.getId(), Instant.now().plusSeconds(3600)), manager(projectId)));

        assertEquals(BudgetException.Code.CATEGORY_CAPACITY_INSUFFICIENT, exception.getCode());
        assertTrue(reviewRepository.findById(review.getId()).isPresent());
        assertTrue(allocationRepository.findByOriginalRequestId(review.getOriginalRequestId()).isEmpty());
        assertFalse(hasExpenseOutcome(review.getOriginalRequestId()));
    }

    @Test
    void rejectsWithRequiredReasonAndPreventsSelfApproval() throws Exception {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        Review ownReview = createReview(budget, "15.00");
        BudgetAccessContext employeeManager = new BudgetAccessContext(
                ownReview.getEmployeeId(), BudgetRole.PROJECT_MANAGER, Set.of(projectId), UUID.randomUUID());
        BudgetException selfApproval = assertThrows(BudgetException.class,
                () -> reviewService.reject(ownReview.getId(), new RejectReviewRequest("No"), employeeManager));
        assertEquals(BudgetException.Code.SELF_APPROVAL, selfApproval.getCode());
        assertTrue(reviewRepository.findById(ownReview.getId()).isPresent());

        BudgetAccessContext manager = manager(projectId);
        ReviewDecisionView rejected = reviewService.reject(ownReview.getId(),
                new RejectReviewRequest("  Not eligible  "), manager);
        assertEquals("REJECTED", rejected.outcome());
        assertEquals("MANAGER_REJECTED", rejected.reasonCode());
        assertTrue(reviewRepository.findById(ownReview.getId()).isEmpty());
        OutboxEvent outcome = outboxEventRepository.findAll().stream()
                .filter(row -> "expense.request.rejected.v1".equals(row.getEventType())
                        && ownReview.getOriginalRequestId().equals(row.getAggregateId()))
                .findFirst().orElseThrow();
        JsonNode payload = objectMapper.readTree(outcome.getPayload());
        assertEquals("REJECTED", payload.get("outcome").asText());
        assertEquals("Not eligible", payload.get("reason").asText());
        assertTrue(hasAuditAction("EXPENSE_REVIEW_REJECTED", ownReview.getId().toString()));
    }

    @Test
    void callerMustBeAssignedAndCategoryMustBelongToReviewBudget() {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        Category category = createCategory(budget, "Equipment", "100.00");
        Review review = createReview(budget, "15.00");

        BudgetException forbidden = assertThrows(BudgetException.class, () -> reviewService.getPendingReview(
                review.getId(), manager(UUID.randomUUID())));
        assertEquals(BudgetException.Code.FORBIDDEN, forbidden.getCode());

        Budget otherBudget = createBudget(UUID.randomUUID(), "USD");
        Category otherCategory = createCategory(otherBudget, "Other", "100.00");
        BudgetException wrongBudget = assertThrows(BudgetException.class, () -> reviewService.approve(review.getId(),
                new ApproveReviewRequest(otherCategory.getId(), Instant.now().plusSeconds(3600)), manager(projectId)));
        assertEquals(BudgetException.Code.CATEGORY_NOT_IN_BUDGET, wrongBudget.getCode());
        assertTrue(reviewRepository.findById(review.getId()).isPresent());
        assertTrue(allocationRepository.findByCategoryId(category.getId()).isEmpty());
    }

    private Budget createBudget(UUID projectId, String currency) {
        Instant now = Instant.now();
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(projectId);
        budget.setCurrency(currency);
        budget.setTotalAmount(new BigDecimal("10000.00"));
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);
        return budgetRepository.saveAndFlush(budget);
    }

    private Category createCategory(Budget budget, String name, String limit) {
        Instant now = Instant.now();
        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budget);
        category.setName(name);
        category.setLimitAmount(new BigDecimal(limit));
        category.setArchived(false);
        category.setCreatedAt(now);
        category.setUpdatedAt(now);
        return categoryRepository.saveAndFlush(category);
    }

    private Review createReview(Budget budget, String amount) {
        UUID requestId = UUID.randomUUID();
        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setRequestId(requestId);
        review.setOriginalRequestId(requestId);
        review.setProjectId(budget.getProjectId());
        review.setEmployeeId(UUID.randomUUID());
        review.setBudget(budget);
        review.setType(ReviewType.INITIAL_SUBMISSION);
        review.setRequestedAmount(new BigDecimal(amount));
        review.setCreatedAt(Instant.now());
        return reviewRepository.saveAndFlush(review);
    }

    private static ExpenseSubmissionEvent submission(UUID eventId, UUID requestId, UUID projectId, String amount) {
        return new ExpenseSubmissionEvent(eventId, ExpenseSubmissionIntakeService.SUBMISSION_EVENT_TYPE, 1,
                requestId, UUID.randomUUID(), projectId, "Equipment", "Needed for project work",
                new BigDecimal(amount), "USD", UUID.randomUUID(), Instant.now());
    }

    private boolean hasExpenseOutcome(UUID requestId) {
        return outboxEventRepository.findAll().stream().anyMatch(row ->
                ("expense.request.approved.v1".equals(row.getEventType())
                        || "expense.request.rejected.v1".equals(row.getEventType()))
                        && requestId.equals(row.getAggregateId()));
    }

    private boolean hasAuditAction(String action, String entityId) {
        return outboxEventRepository.findAll().stream().anyMatch(row -> {
            if (!"audit.entity-action.v1".equals(row.getEventType())) {
                return false;
            }
            try {
                JsonNode payload = objectMapper.readTree(row.getPayload());
                return action.equals(payload.path("action").asText())
                        && entityId.equals(payload.path("entityId").asText());
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    private static BudgetAccessContext manager(UUID projectId) {
        return new BudgetAccessContext(UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(projectId), UUID.randomUUID());
    }
}