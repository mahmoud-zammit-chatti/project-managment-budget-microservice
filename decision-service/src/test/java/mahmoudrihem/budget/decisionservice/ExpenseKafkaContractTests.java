package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import mahmoudrihem.budget.decisionservice.domain.AllocationStatus;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.expense.AllocationLifecycleEvent;
import mahmoudrihem.budget.decisionservice.expense.AdditionalFundingDecisionEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationOutboxPublisher;
import mahmoudrihem.budget.decisionservice.expense.ExpenseDecisionEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseDecisionOutboxPublisher;
import mahmoudrihem.budget.decisionservice.expense.ExpenseFinalAmountSubmittedEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSpendingUpdateEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionIntakeService;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExpenseKafkaContractTests {
    private static final UUID REQUEST_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID PROJECT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID EMPLOYEE_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID ALLOCATION_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID SUBMISSION_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID CATEGORY_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID ACTOR_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID CORRELATION_ID = REQUEST_ID;
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-02T03:04:05Z");
    private static final Instant DEADLINE = Instant.parse("2026-02-01T00:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void decisionConsumesExpenseRequestSpendingAndFinalSubmissionFixtures() throws Exception {
        ExpenseSubmissionEvent request = mapper.readValue(fixture("expense-submitted-v1.json"),
            ExpenseSubmissionEvent.class);
        assertThat(request.eventType()).isEqualTo(ExpenseSubmissionIntakeService.SUBMISSION_EVENT_TYPE);
        assertThat(request.eventVersion()).isEqualTo(1);
        assertThat(request.requestId()).isEqualTo(REQUEST_ID);
        assertThat(request.employeeId()).isEqualTo(EMPLOYEE_ID);
        assertThat(request.currency()).isEqualTo("USD");
        assertThat(request.correlationId()).isEqualTo(REQUEST_ID);

        ExpenseSpendingUpdateEvent spending = mapper.readValue(fixture("expense-spending-updated-v1.json"),
            ExpenseSpendingUpdateEvent.class);
        assertThat(spending.amountSpent()).isEqualByComparingTo("25.25");
        assertThat(spending.currency()).isEqualTo("USD");
        assertThat(spending.allocationId()).isEqualTo(ALLOCATION_ID);

        ExpenseFinalAmountSubmittedEvent finalAmount = mapper.readValue(
            fixture("expense-final-submitted-v1.json"), ExpenseFinalAmountSubmittedEvent.class);
        assertThat(finalAmount.finalAmount()).isEqualByComparingTo("30.50");
        assertThat(finalAmount.currency()).isEqualTo("USD");
        assertThat(finalAmount.submissionId()).isEqualTo(SUBMISSION_ID);
        assertThat(finalAmount.allocationId()).isEqualTo(ALLOCATION_ID);
    }

    @Test
    void decisionOutcomeDtosMatchSharedVersionOneWireFixtures() throws Exception {
        ExpenseDecisionEvent approval = new ExpenseDecisionEvent(
            UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
            ExpenseDecisionOutboxPublisher.APPROVED_EVENT_TYPE, 1, REQUEST_ID, EMPLOYEE_ID, PROJECT_ID,
            "APPROVED", null, null, CATEGORY_ID, ALLOCATION_ID, new BigDecimal("100.00"), "USD", DEADLINE,
            CORRELATION_ID, OCCURRED_AT, ACTOR_ID.toString());
        assertMatches("decision-approved-v1.json", approval);

        AllocationLifecycleEvent finalOutcome = new AllocationLifecycleEvent(
            UUID.fromString("dddddddd-dddd-4ddd-8ddd-dddddddddddd"),
            ExpenseAllocationOutboxPublisher.FINAL_AMOUNT_APPROVED_EVENT_TYPE, 1, REQUEST_ID, SUBMISSION_ID,
            ALLOCATION_ID, EMPLOYEE_ID, PROJECT_ID, "USD", "APPROVED", "FINAL_AMOUNT_APPROVED", null,
            new BigDecimal("100.00"), new BigDecimal("30.50"), new BigDecimal("30.50"),
            new BigDecimal("69.50"), "ACTIVE", DEADLINE, CORRELATION_ID, OCCURRED_AT, ACTOR_ID.toString());
        assertMatches("decision-final-approved-v1.json", finalOutcome);
    }

    @Test
    void additionalFundingOutcomeMatchesSharedWireFixture() throws Exception {
        AdditionalFundingDecisionEvent event = new AdditionalFundingDecisionEvent(
            UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
            ExpenseAllocationOutboxPublisher.ADDITIONAL_FUNDING_APPROVED_EVENT_TYPE, 1,
            REQUEST_ID, SUBMISSION_ID, ALLOCATION_ID, EMPLOYEE_ID, PROJECT_ID, "APPROVED", null, null,
            new BigDecimal("20.00"), new BigDecimal("120.00"), "USD", "ACTIVE", DEADLINE,
            null, CORRELATION_ID, OCCURRED_AT);
        assertMatches("decision-additional-funding-approved-v1.json", event);
    }

    @Test
    void decisionPublishersIncludeAllocationAndFinalSubmissionIdsWithIsoTimestamps() throws Exception {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        ExpenseDecisionOutboxPublisher decisionPublisher = new ExpenseDecisionOutboxPublisher(repository);
        ExpenseAllocationOutboxPublisher allocationPublisher = new ExpenseAllocationOutboxPublisher(repository);
        Review review = mock(Review.class);
        Allocation allocation = mock(Allocation.class);
        Category category = mock(Category.class);
        Budget budget = mock(Budget.class);

        when(review.getOriginalRequestId()).thenReturn(REQUEST_ID);
        when(review.getEmployeeId()).thenReturn(EMPLOYEE_ID);
        when(review.getProjectId()).thenReturn(PROJECT_ID);
        when(review.getAllocation()).thenReturn(allocation);
        when(review.getRequestId()).thenReturn(SUBMISSION_ID);
        when(review.getRequestedAmount()).thenReturn(new BigDecimal("30.50"));
        when(allocation.getId()).thenReturn(ALLOCATION_ID);
        when(allocation.getOriginalRequestId()).thenReturn(REQUEST_ID);
        when(allocation.getEmployeeId()).thenReturn(EMPLOYEE_ID);
        when(allocation.getCategory()).thenReturn(category);
        when(allocation.getApprovedAmount()).thenReturn(new BigDecimal("100.00"));
        when(allocation.getAmountSpent()).thenReturn(new BigDecimal("30.50"));
        when(allocation.getDeadline()).thenReturn(DEADLINE);
        when(allocation.getStatus()).thenReturn(AllocationStatus.AWAITING_MANAGER_REVIEW);
        when(category.getId()).thenReturn(CATEGORY_ID);
        when(category.getBudget()).thenReturn(budget);
        when(category.getBudget().getProjectId()).thenReturn(PROJECT_ID);
        when(budget.getCurrency()).thenReturn("USD");

        decisionPublisher.publishApproval(review, allocation, ACTOR_ID, CORRELATION_ID, OCCURRED_AT);
        allocationPublisher.publishFinalAmountRejected(review, "Please correct the submitted amount.",
            ACTOR_ID, CORRELATION_ID, OCCURRED_AT);
        allocationPublisher.publishExpired(allocation, null, OCCURRED_AT);

        ArgumentCaptor<OutboxEvent> events = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(repository, times(3)).save(events.capture());
        JsonNode approval = mapper.readTree(events.getAllValues().getFirst().getPayload());
        assertThat(approval.get("allocationId").asText()).isEqualTo(ALLOCATION_ID.toString());
        assertThat(approval.get("eventVersion").asInt()).isEqualTo(1);
        assertThat(approval.get("occurredAt").asText()).isEqualTo(OCCURRED_AT.toString());

        JsonNode rejectedSubmission = mapper.readTree(events.getAllValues().get(1).getPayload());
        assertThat(rejectedSubmission.get("submissionId").asText()).isEqualTo(SUBMISSION_ID.toString());
        assertThat(rejectedSubmission.get("allocationId").asText()).isEqualTo(ALLOCATION_ID.toString());
        assertThat(rejectedSubmission.get("occurredAt").asText()).isEqualTo(OCCURRED_AT.toString());

        JsonNode expiredAllocation = mapper.readTree(events.getAllValues().get(2).getPayload());
        assertThat(expiredAllocation.get("eventType").asText())
            .isEqualTo(ExpenseAllocationOutboxPublisher.ALLOCATION_EXPIRED_EVENT_TYPE);
        assertThat(expiredAllocation.get("correlationId").isTextual()).isTrue();
    }

    private void assertMatches(String fileName, Object event) throws Exception {
        assertThat(mapper.readTree(mapper.writeValueAsString(event))).isEqualTo(mapper.readTree(fixture(fileName)));
    }

    private static String fixture(String fileName) throws Exception {
        return Files.readString(Path.of("..", "integration-contracts", "v1", fileName));
    }
}