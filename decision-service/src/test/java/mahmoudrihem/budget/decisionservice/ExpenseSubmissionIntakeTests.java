package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionIntakeService;
import mahmoudrihem.budget.decisionservice.expense.ExpenseSubmissionResult;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.InboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.repository.ProcessedRequestRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false"
})
class ExpenseSubmissionIntakeTests {
    @Autowired
    private ExpenseSubmissionIntakeService intakeService;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private InboxEventRepository inboxEventRepository;

    @Autowired
    private ProcessedRequestRepository processedRequestRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void createsCategoryUnassignedReviewAndAuditForProjectWithBudget() {
        UUID projectId = UUID.randomUUID();
        Budget budget = createBudget(projectId, "USD");
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), projectId, new BigDecimal("42.50"));

        assertEquals(ExpenseSubmissionResult.REVIEW_CREATED, intakeService.handle(event));

        Review review = reviewRepository.findByRequestId(event.requestId()).orElseThrow();
        assertEquals(event.requestId(), review.getOriginalRequestId());
        assertEquals(event.employeeId(), review.getEmployeeId());
        assertEquals(event.projectId(), review.getProjectId());
        assertEquals(budget.getId(), review.getBudget().getId());
        assertEquals(null, review.getCategory());
        assertEquals(0, new BigDecimal("42.50").compareTo(review.getRequestedAmount()));
        assertTrue(inboxEventRepository.existsById(event.eventId()));
        assertTrue(processedRequestRepository.existsById(event.requestId()));
        assertTrue(outboxEventRepository.findAll().stream().anyMatch(outbox ->
                "audit.entity-action.v1".equals(outbox.getEventType()) && review.getId().equals(outbox.getAggregateId())
                        && "EXPENSE_REVIEW_CREATED".equals(action(outbox))));
        assertFalse(hasDecisionOutcome(event.requestId()));
    }

    @Test
    void rejectsSubmissionWithoutProjectBudgetAndWritesOutcomeAndAuditAtomically() throws Exception {
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("20.00"));

        assertEquals(ExpenseSubmissionResult.REJECTED_NO_BUDGET, intakeService.handle(event));

        assertTrue(inboxEventRepository.existsById(event.eventId()));
        assertTrue(processedRequestRepository.existsById(event.requestId()));
        assertTrue(reviewRepository.findByRequestId(event.requestId()).isEmpty());
        OutboxEvent decision = decisionOutcome(event.requestId());
        JsonNode payload = objectMapper.readTree(decision.getPayload());
        assertEquals("expense.request.rejected.v1", payload.get("eventType").asText());
        assertEquals(1, payload.get("eventVersion").asInt());
        assertEquals(event.requestId().toString(), payload.get("requestId").asText());
        assertEquals("NO_PROJECT_BUDGET", payload.get("reasonCode").asText());
        assertEquals(event.requestId(), decision.getAggregateId());
        assertTrue(outboxEventRepository.findAll().stream().anyMatch(outbox ->
                "audit.entity-action.v1".equals(outbox.getEventType())
                        && event.requestId().equals(outbox.getAggregateId())
                        && "EXPENSE_REQUEST_REJECTED_NO_BUDGET".equals(action(outbox))));
    }

    @Test
    void deduplicatesRepeatedEventIdsWithoutRepeatingBusinessEffects() {
        UUID projectId = UUID.randomUUID();
        createBudget(projectId, "USD");
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), projectId, new BigDecimal("10.00"));

        assertEquals(ExpenseSubmissionResult.REVIEW_CREATED, intakeService.handle(event));
        assertEquals(ExpenseSubmissionResult.DUPLICATE_EVENT, intakeService.handle(event));

        assertEquals(1, reviewRepository.findAll().stream().filter(review -> event.requestId().equals(review.getRequestId())).count());
        assertEquals(1, outboxEventRepository.findAll().stream().filter(outbox ->
                "audit.entity-action.v1".equals(outbox.getEventType()) && "EXPENSE_REVIEW_CREATED".equals(action(outbox))
                        && event.requestId().toString().equals(detail(outbox, "requestId"))).count());
    }

    @Test
    void deduplicatesBusinessRequestAfterTemporaryReviewHasBeenCreated() {
        UUID projectId = UUID.randomUUID();
        createBudget(projectId, "USD");
        UUID requestId = UUID.randomUUID();
        ExpenseSubmissionEvent original = submission(UUID.randomUUID(), requestId, projectId, new BigDecimal("10.00"));
        ExpenseSubmissionEvent redeliveryWithNewEventId = submission(UUID.randomUUID(), requestId, projectId, new BigDecimal("10.00"));

        assertEquals(ExpenseSubmissionResult.REVIEW_CREATED, intakeService.handle(original));
        assertEquals(ExpenseSubmissionResult.DUPLICATE_REQUEST, intakeService.handle(redeliveryWithNewEventId));

        assertTrue(inboxEventRepository.existsById(original.eventId()));
        assertTrue(inboxEventRepository.existsById(redeliveryWithNewEventId.eventId()));
        assertEquals(1, reviewRepository.findAll().stream().filter(review -> requestId.equals(review.getRequestId())).count());
        assertEquals(1, outboxEventRepository.findAll().stream().filter(outbox ->
                "audit.entity-action.v1".equals(outbox.getEventType()) && "EXPENSE_REVIEW_CREATED".equals(action(outbox))
                        && requestId.toString().equals(detail(outbox, "requestId"))).count());
    }

    @Test
    void rejectsSubmissionWithUnsupportedBudgetCurrencyPrecision() throws Exception {
        UUID projectId = UUID.randomUUID();
        createBudget(projectId, "EUR");
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), projectId,
                new BigDecimal("1.234"), "EUR");

        assertEquals(ExpenseSubmissionResult.REJECTED_INVALID_AMOUNT, intakeService.handle(event));

        assertTrue(inboxEventRepository.existsById(event.eventId()));
        assertTrue(processedRequestRepository.existsById(event.requestId()));
        assertTrue(reviewRepository.findByRequestId(event.requestId()).isEmpty());
        JsonNode payload = objectMapper.readTree(decisionOutcome(event.requestId()).getPayload());
        assertEquals("INVALID_CURRENCY_PRECISION", payload.get("reasonCode").asText());
    }

    @Test
    void doesNotCreateReviewWhenExpenseCurrencyDiffersFromBudgetCurrency() throws Exception {
        ExpenseSubmissionEvent fixture = objectMapper.readValue(
                Files.readString(Path.of("..", "integration-contracts", "v1", "expense-submitted-v1.json")),
                ExpenseSubmissionEvent.class);
        UUID projectId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        ExpenseSubmissionEvent event = new ExpenseSubmissionEvent(
                UUID.randomUUID(), fixture.eventType(), fixture.eventVersion(), requestId,
                fixture.employeeId(), projectId, fixture.title(), fixture.reason(), fixture.amount(), fixture.currency(),
                requestId, fixture.occurredAt());
        createBudget(projectId, "EUR");

        assertEquals(ExpenseSubmissionResult.REJECTED_CURRENCY_MISMATCH, intakeService.handle(event));
        assertTrue(reviewRepository.findByRequestId(event.requestId()).isEmpty());
        JsonNode payload = objectMapper.readTree(decisionOutcome(event.requestId()).getPayload());
        assertEquals("CURRENCY_MISMATCH", payload.get("reasonCode").asText());
        assertEquals("USD", payload.get("currency").asText());
    }

    @Test
    @Transactional
    void ignoresDecisionOutboxEventsWhenSelectingAuditEvents() {
        ExpenseSubmissionEvent event = submission(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("15.00"));
        intakeService.handle(event);

        List<OutboxEvent> auditEvents = outboxEventRepository.lockUnpublished(
                Instant.now(), org.springframework.data.domain.PageRequest.of(0, 100));
        assertTrue(auditEvents.stream().allMatch(outbox -> "audit.entity-action.v1".equals(outbox.getEventType())));
        assertTrue(outboxEventRepository.lockUnpublishedByEventTypes(
                List.of("expense.request.rejected.v1"), Instant.now(), org.springframework.data.domain.PageRequest.of(0, 100)
        ).stream().allMatch(outbox -> "expense.request.rejected.v1".equals(outbox.getEventType())));
    }

    private Budget createBudget(UUID projectId, String currency) {
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(projectId);
        budget.setCurrency(currency);
        budget.setTotalAmount(new BigDecimal("10000.00"));
        budget.setCreatedAt(Instant.now());
        budget.setUpdatedAt(Instant.now());
        return budgetRepository.saveAndFlush(budget);
    }

    private static ExpenseSubmissionEvent submission(UUID eventId, UUID requestId, UUID projectId, BigDecimal amount) {
        return submission(eventId, requestId, projectId, amount, "USD");
    }

    private static ExpenseSubmissionEvent submission(
            UUID eventId, UUID requestId, UUID projectId, BigDecimal amount, String currency
    ) {
        return new ExpenseSubmissionEvent(
                eventId, ExpenseSubmissionIntakeService.SUBMISSION_EVENT_TYPE, 1, requestId, UUID.randomUUID(), projectId,
                "Equipment", "Needed for project work", amount, currency, UUID.randomUUID(), Instant.now()
        );
    }

    private boolean hasDecisionOutcome(UUID requestId) {
        return outboxEventRepository.findAll().stream().anyMatch(outbox ->
                "expense.request.rejected.v1".equals(outbox.getEventType()) && requestId.equals(outbox.getAggregateId()));
    }

    private OutboxEvent decisionOutcome(UUID requestId) {
        return outboxEventRepository.findAll().stream().filter(outbox ->
                "expense.request.rejected.v1".equals(outbox.getEventType()) && requestId.equals(outbox.getAggregateId())
        ).findFirst().orElseThrow();
    }

    private String action(OutboxEvent outbox) {
        try {
            return objectMapper.readTree(outbox.getPayload()).get("action").asText();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String detail(OutboxEvent outbox, String key) {
        try {
            return objectMapper.readTree(outbox.getPayload()).get("details").get(key).asText();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}