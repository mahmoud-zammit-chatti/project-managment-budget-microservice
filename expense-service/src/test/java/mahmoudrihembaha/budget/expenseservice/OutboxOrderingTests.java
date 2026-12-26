package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.outbox.DeliveryStatus;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxRepository;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class OutboxOrderingTests {
    @Autowired private ExpenseService expensesService;
    @Autowired private ExpenseRepository expenses;
    @Autowired private OutboxRepository outbox;

    @Test
    @Transactional
    void laterRequestEventsWaitForEarlierKafkaDelivery() {
        UUID employeeId = UUID.randomUUID();
        var response = expensesService.create(new CreateExpenseRequest(UUID.randomUUID(), "Travel",
            "Client visit", new BigDecimal("10.00"), "USD"), employeeId);
        UUID requestId = response.requestId();
        UUID allocationId = UUID.randomUUID();
        Expense expense = expenses.findById(requestId).orElseThrow();
        expense.recordApproval();
        expense.recordAllocation(allocationId, new BigDecimal("10.00"), Instant.now().plusSeconds(3600));
        expenses.saveAndFlush(expense);
        expensesService.updateSpending(requestId, employeeId, new BigDecimal("3.00"));

        var events = outbox.findByRequestId(requestId);
        UUID submissionEventId = events.stream().filter(event -> event.getEventType() == EventType.EXPENSE_CREATED)
            .findFirst().orElseThrow().getEventId();
        UUID spendingEventId = events.stream().filter(event -> event.getEventType() == EventType.SPENDING_UPDATED)
            .findFirst().orElseThrow().getEventId();

        assertThat(outbox.findDueKafkaIds(DeliveryStatus.PENDING, DeliveryStatus.DELIVERED,
            Instant.now(), PageRequest.of(0, 20))).containsExactly(submissionEventId);

        outbox.findById(submissionEventId).orElseThrow().acknowledge(
            mahmoudrihembaha.budget.expenseservice.outbox.Destination.KAFKA);
        outbox.flush();

        assertThat(outbox.findDueKafkaIds(DeliveryStatus.PENDING, DeliveryStatus.DELIVERED,
            Instant.now(), PageRequest.of(0, 20))).containsExactly(spendingEventId);
    }
}
