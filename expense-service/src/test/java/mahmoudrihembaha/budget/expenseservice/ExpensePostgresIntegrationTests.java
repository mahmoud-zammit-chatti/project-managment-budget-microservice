package mahmoudrihembaha.budget.expenseservice;

import jakarta.persistence.EntityManager;
import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.outbox.*;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.springframework.data.domain.PageRequest;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("postgres-test")
@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@Transactional
class ExpensePostgresIntegrationTests {

    @Autowired
    private ExpenseRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Autowired private ExpenseService service;
    @Autowired private OutboxRepository outbox;
    @Autowired private OutboxDeliveryWorker worker;

    @Test
    void persistsAndTracksIndependentDeliveries() {
        UUID employeeId = UUID.randomUUID();
        var expense = service.create(new CreateExpenseRequest(UUID.randomUUID(), "Training",
            "Conference", BigDecimal.TEN, "TND"), employeeId);
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        assertThat(outbox.findDueIds(DeliveryStatus.PENDING, Instant.now(), true, true, PageRequest.of(0, 100)))
            .contains(event.getEventId());

        var kafkaCalls = new AtomicInteger();
        var auditCalls = new AtomicInteger();
        OutboxSender kafka = new TestSender(Destination.KAFKA, kafkaCalls, false);
        OutboxSender audit = new TestSender(Destination.AUDIT, auditCalls, true);
        worker.deliver(event.getEventId(), kafka);
        worker.deliver(event.getEventId(), audit);
        worker.deliver(event.getEventId(), kafka);

        assertThat(kafkaCalls.get()).isEqualTo(1);
        assertThat(auditCalls.get()).isEqualTo(1);
        assertThat(event.getKafkaStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(event.getAuditStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(event.getAuditAttempts()).isEqualTo(1);
    }

    private record TestSender(Destination destination, AtomicInteger calls, boolean fail) implements OutboxSender {
        @Override
        public void send(OutboxEvent event) {
            calls.incrementAndGet();
            if (fail) {
                throw new IllegalStateException("Simulated failure");
            }
        }
    }
    @Test
    void savesAndReloadsExpenseFromPostgres() {
        Expense expense = repository.saveAndFlush(new Expense(UUID.randomUUID(), "employee-001", "Conference", "Training attendance",
            new BigDecimal("400.125"), "TND"
        ));
        var requestId = expense.getRequestId();
        entityManager.clear();

        Expense stored = repository.findById(requestId).orElseThrow();
        assertThat(requestId).isNotNull();
        assertThat(stored.getRequestedAmount()).isEqualByComparingTo("400.125");
        assertThat(stored.getStatus()).isEqualTo(ExpenseStatus.PENDING_DECISION);
        assertThat(stored.getCreatedAt()).isNotNull();
        assertThat(stored.getVersion()).isNotNull();
    }
}