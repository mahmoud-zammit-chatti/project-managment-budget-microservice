package mahmoudrihem.budget.decisionservice;

import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.expense.ExpenseAllocationOutboxPublisher;
import mahmoudrihem.budget.decisionservice.expense.ExpenseDecisionOutboxDispatcher;
import mahmoudrihem.budget.decisionservice.expense.ExpenseDecisionOutboxPublisher;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExpenseDecisionOutboxDispatcherTests {
    @Test
    void publishesDecisionEventsToConfiguredTopicWithRequestIdKey() {
        UUID requestId = UUID.randomUUID();
        OutboxEvent event = pendingEvent(requestId, ExpenseDecisionOutboxPublisher.APPROVED_EVENT_TYPE, "payload");
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        ExpenseDecisionOutboxDispatcher dispatcher = new ExpenseDecisionOutboxDispatcher(
                repository, kafkaTemplate, "expense.decisions.v1", 10, 1000, 1000, 4000);
        when(repository.lockUnpublishedByEventTypes(any(), any(Instant.class), eq(PageRequest.of(0, 10))))
                .thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.publishBatch();

        ArgumentCaptor<ProducerRecord<String, String>> records = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(records.capture());
        ProducerRecord<String, String> record = records.getValue();
        assertEquals("expense.decisions.v1", record.topic());
        assertEquals(requestId.toString(), record.key());
        assertEquals(ExpenseDecisionOutboxPublisher.APPROVED_EVENT_TYPE,
                new String(record.headers().lastHeader("event-type").value(), StandardCharsets.UTF_8));
    }

    @Test
    void failedEventBlocksLaterEventsForTheSameRequestButNotOtherRequests() {
        OutboxEvent failed = pendingEvent(UUID.randomUUID(), ExpenseDecisionOutboxPublisher.EVENT_TYPE, "failed");
        OutboxEvent blocked = pendingEvent(failed.getAggregateId(),
                ExpenseAllocationOutboxPublisher.FINAL_AMOUNT_APPROVED_EVENT_TYPE, "blocked");
        OutboxEvent otherRequest = pendingEvent(UUID.randomUUID(),
                ExpenseDecisionOutboxPublisher.APPROVED_EVENT_TYPE, "other");
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        ExpenseDecisionOutboxDispatcher dispatcher = new ExpenseDecisionOutboxDispatcher(
                repository, kafkaTemplate, "expense.decisions.v1", 10, 1000, 1000, 4000);
        when(repository.lockUnpublishedByEventTypes(any(), any(Instant.class), eq(PageRequest.of(0, 10))))
                .thenReturn(List.of(failed, blocked, otherRequest));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            if ("failed".equals(record.value())) {
                CompletableFuture<SendResult<String, String>> result = new CompletableFuture<>();
                result.completeExceptionally(new IllegalStateException("Kafka unavailable"));
                return result;
            }
            return CompletableFuture.completedFuture(null);
        });

        dispatcher.publishBatch();

        verify(kafkaTemplate, times(2)).send(any(ProducerRecord.class));
        assertEquals(1, failed.getAttempts());
        assertNull(failed.getPublishedAt());
        assertEquals(failed.getLastAttemptAt().plusSeconds(1), failed.getNextAttemptAt());
        assertEquals(0, blocked.getAttempts());
        assertNull(blocked.getPublishedAt());
        assertEquals(1, otherRequest.getAttempts());
        assertNotNull(otherRequest.getPublishedAt());
    }

    private static OutboxEvent pendingEvent(UUID aggregateId, String eventType, String payload) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(payload);
        event.setCreatedAt(Instant.now());
        return event;
    }
}