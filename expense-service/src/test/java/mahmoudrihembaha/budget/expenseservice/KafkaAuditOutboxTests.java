package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.audit.AuditResilience;
import mahmoudrihembaha.budget.expenseservice.audit.AuditKafkaEvent;
import mahmoudrihembaha.budget.expenseservice.audit.KafkaAuditOutboxSender;
import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.outbox.*;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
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

    private static final String TOPIC = "audit.events.v1";

    @Autowired private ExpenseService expenses;
    @Autowired private OutboxRepository outbox;
    @Autowired private OutboxDeliveryWorker worker;
    @Autowired private ObjectMapper mapper;

    @Test
    @SuppressWarnings("unchecked")
    void publishesCompleteAuditEventAndRetriesOnlyBrokerFailures() {
        UUID employeeId = UUID.randomUUID();
        var expense = expenses.create(new CreateExpenseRequest(UUID.randomUUID(), "Training",
            "Conference", new BigDecimal("12.345"), "TND"), employeeId);
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenReturn(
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

        var records = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, times(2)).send(records.capture());
        ProducerRecord<String, String> firstRecord = records.getAllValues().getFirst();
        ProducerRecord<String, String> secondRecord = records.getAllValues().getLast();
        assertThat(firstRecord.topic()).isEqualTo(TOPIC);
        assertThat(firstRecord.key()).isEqualTo(expense.requestId().toString());
        var first = mapper.readValue(firstRecord.value(), AuditKafkaEvent.class);
        var second = mapper.readValue(secondRecord.value(), AuditKafkaEvent.class);
        assertThat(first).isEqualTo(second);
        assertThat(first.eventId()).isEqualTo(event.getEventId());
        assertThat(first.eventType()).isEqualTo("audit.entity-action.v1");
        assertThat(first.eventVersion()).isEqualTo(1);
        assertThat(first.entityType()).isEqualTo("EXPENSE_REQUEST");
        assertThat(first.entityId()).isEqualTo(expense.requestId().toString());
        assertThat(first.action()).isEqualTo(EventType.EXPENSE_CREATED.wireType());
        assertThat(first.projectId()).isEqualTo(expense.projectId());
        assertThat(first.actorId()).isEqualTo(employeeId);
        assertThat(first.actorRole()).isEqualTo("EMPLOYEE");
        assertThat(first.occurredAt()).isNotNull();
        assertThat(first.correlationId()).isEqualTo(expense.requestId());
        assertThat(first.details()).containsEntry("amount", "12.345").containsEntry("currency", "TND");
        assertThat(event.isFullyDelivered()).isTrue();
        assertThat(businessCalls.get()).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedAuditPublicationDoesNotResendBusinessEvent() {
        var expense = expenses.create(new CreateExpenseRequest(UUID.randomUUID(), "Travel",
            "Trip", BigDecimal.TEN, "TND"), UUID.randomUUID());
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class)))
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
        verify(kafka, times(1)).send(any(ProducerRecord.class));
        assertThat(event.getKafkaStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(event.getAuditStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(event.getAuditAttempts()).isEqualTo(1);
        assertThat(calls.get()).isEqualTo(1);
    }
}
