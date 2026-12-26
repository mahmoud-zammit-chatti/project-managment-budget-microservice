package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;
import mahmoudrihembaha.budget.expenseservice.kafka.DecisionEvent;
import mahmoudrihembaha.budget.expenseservice.kafka.DecisionEventService;
import mahmoudrihembaha.budget.expenseservice.kafka.DeferredDecisionEventReplayer;
import mahmoudrihembaha.budget.expenseservice.kafka.DeferredDecisionEventRepository;
import mahmoudrihembaha.budget.expenseservice.kafka.KafkaTopics;
import mahmoudrihembaha.budget.expenseservice.kafka.ProcessedEventRepository;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DeferredDecisionEventReplayTests {
    @Autowired private ExpenseService expenses;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private DecisionEventService decisionEvents;
    @Autowired private DeferredDecisionEventRepository deferredEvents;
    @Autowired private DeferredDecisionEventReplayer replayer;
    @Autowired private ProcessedEventRepository processedEvents;

    @Test
    @Transactional
    void defersLifecycleEventUntilItsAllocationPrerequisiteArrives() {
        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        var expense = expenses.create(new CreateExpenseRequest(projectId, "Travel", "Client visit",
            new BigDecimal("10.00"), "USD"), employeeId);
        UUID allocationId = UUID.randomUUID();
        DecisionEvent expired = new DecisionEvent(
            UUID.randomUUID(), "expense.allocation.expired.v1", 1, expense.requestId(), employeeId, projectId,
            "EXPIRED", null, null, null, allocationId, null, null, null, null, null,
            "EXPIRED", null, Instant.now().plusSeconds(3600), expense.requestId(), Instant.now(), "decision-service");

        decisionEvents.process(KafkaTopics.DECISIONS, expired);
        assertThat(deferredEvents.findByEventId(expired.eventId())).isPresent();
        assertThat(processedEvents.existsById(expired.eventId())).isFalse();

        Expense storedExpense = expenseRepository.findById(expense.requestId()).orElseThrow();
        storedExpense.recordApproval();
        storedExpense.recordAllocation(allocationId, new BigDecimal("10.00"), Instant.now().plusSeconds(3600));
        expenseRepository.saveAndFlush(storedExpense);

        replayer.replay(expired.eventId());

        assertThat(deferredEvents.findByEventId(expired.eventId())).isEmpty();
        assertThat(processedEvents.existsById(expired.eventId())).isTrue();
        assertThat(expenseRepository.findById(expense.requestId()).orElseThrow().getStatus())
            .isEqualTo(ExpenseStatus.EXPIRED);
    }
}