package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.audit.AuditResilience;
import mahmoudrihembaha.budget.expenseservice.audit.KafkaAuditOutboxSender;
import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.outbox.*;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class KafkaAuditOutboxTests {

    private static final String TOPIC = "audit.expense.events.v1";

    @Autowired private ExpenseService expenses;
    @Autowired private OutboxRepository outbox;
    @Autowired private OutboxDeliveryWorker worker;
    @Autowired private ObjectMapper mapper;

    @Test
    @SuppressWarnings("unchecked")
    void publishesCompleteAuditEventAndRetriesOnlyBrokerFailures() {
        var expense = expenses.create(new CreateExpenseRequest(UUID.randomUUID(), "emp-a", "Training",
            "Conference", new BigDecimal("12.345"), "TND"));
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(eq(TOPIC), anyString(), anyString())).thenReturn(
            CompletableFuture.failedFuture(new TimeoutException("Broker unavailable")),
            CompletableFuture.completedFuture(null));
        var sender = new KafkaAuditOutboxSender(kafka, mapper, AuditResilience.defaults(3000), TOPIC);
        var businessCalls = new AtomicInteger();
        var business = new OutboxSender() {
            public Destination destination() { return Destination.KAFKA; }
            public void send(OutboxEvent e) { businessCalls.incrementAndGet(); }
        };

        worker.deliver(event.getEventId(), business);
        worker.deliver(event.getEventId(), sender);
        worker.deliver(event.getEventId(), sender);
        worker.deliver(event.getEventId(), business);

        var payload = ArgumentCaptor.forClass(String.class);
        verify(kafka, times(2)).send(eq(TOPIC), eq(expense.requestId().toString()), payload.capture());
        var first = mapper.readValue(payload.getAllValues().getFirst(), ExpenseEvent.class);
        var second = mapper.readValue(payload.getAllValues().getLast(), ExpenseEvent.class);
        assertThat(first).isEqualTo(second);
        assertThat(first.eventId()).isEqualTo(event.getEventId());
        assertThat(first.requestId()).isEqualTo(expense.requestId());
        assertThat(first.projectId()).isEqualTo(expense.projectId());
        assertThat(first.eventType()).isEqualTo(EventType.EXPENSE_CREATED);
        assertThat(first.amount()).isEqualByComparingTo("12.345");
        assertThat(first.currency()).isEqualTo("TND");
        assertThat(first.actorId()).isEqualTo("emp-a");
        assertThat(first.timestamp()).isNotNull();
        assertThat(first.schemaVersion()).isEqualTo(1);
        assertThat(event.isFullyDelivered()).isTrue();
        assertThat(businessCalls.get()).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedAuditPublicationDoesNotResendBusinessEvent() {
        var expense = expenses.create(new CreateExpenseRequest(UUID.randomUUID(), "emp-b", "Travel",
            "Trip", BigDecimal.TEN, "TND"));
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(eq(TOPIC), anyString(), anyString()))
            .thenReturn(CompletableFuture.failedFuture(new SerializationException("Invalid payload")));
        var sender = new KafkaAuditOutboxSender(kafka, mapper, AuditResilience.defaults(3000), TOPIC);
        var calls = new AtomicInteger();
        var business = new OutboxSender() {
            public Destination destination() { return Destination.KAFKA; }
            public void send(OutboxEvent e) { calls.incrementAndGet(); }
        };
        worker.deliver(event.getEventId(), business);
        worker.deliver(event.getEventId(), sender);
        worker.deliver(event.getEventId(), business);
        verify(kafka, times(1)).send(eq(TOPIC), anyString(), anyString());
        assertThat(event.getKafkaStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(event.getAuditStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(event.getAuditAttempts()).isEqualTo(1);
        assertThat(calls.get()).isEqualTo(1);
    }
}
