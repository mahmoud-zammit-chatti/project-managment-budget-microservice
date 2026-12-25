package mahmoudrihem.budget.decisionservice;

import mahmoudrihem.budget.decisionservice.audit.AuditOutboxDispatcher;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditOutboxDispatcherTests {
    private OutboxEventRepository outboxEventRepository;
    private KafkaTemplate<String, String> kafkaTemplate;
    private AuditOutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        outboxEventRepository = mock(OutboxEventRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        dispatcher = new AuditOutboxDispatcher(outboxEventRepository, kafkaTemplate, "audit.events.v1", 10, 1000, 1000, 4000);
    }

    @Test
    void publishesOutboxPayloadUsingEntityIdAsKafkaKeyAndMarksItPublished() {
        UUID entityId = UUID.randomUUID();
        OutboxEvent event = pendingEvent(entityId);
        when(outboxEventRepository.lockUnpublished(any(Instant.class), org.mockito.ArgumentMatchers.eq(PageRequest.of(0, 10))))
                .thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.publishBatch();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        assertEquals("audit.events.v1", captor.getValue().topic());
        assertEquals(entityId.toString(), captor.getValue().key());
        assertEquals("{\"eventId\":\"event\"}", captor.getValue().value());
        assertEquals(1, event.getAttempts());
        assertNotNull(event.getPublishedAt());
        assertNull(event.getLastError());
    }

    @Test
    void retainsFailedOutboxEventForRetryAndRecordsTheError() {
        OutboxEvent event = pendingEvent(UUID.randomUUID());
        when(outboxEventRepository.lockUnpublished(any(Instant.class), org.mockito.ArgumentMatchers.eq(PageRequest.of(0, 10))))
                .thenReturn(List.of(event));
        CompletableFuture<SendResult<String, String>> failedSend = new CompletableFuture<>();
        failedSend.completeExceptionally(new IllegalStateException("Kafka unavailable"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failedSend);

        dispatcher.publishBatch();

        assertEquals(1, event.getAttempts());
        assertNull(event.getPublishedAt());
        assertTrue(event.getLastError().contains("Kafka unavailable"));
        assertNotNull(event.getLastAttemptAt());
        assertEquals(event.getLastAttemptAt().plusSeconds(1), event.getNextAttemptAt());
    }

    @Test
    void failedAuditEventBlocksLaterEventsForSameEntityButNotOtherEntities() {
        OutboxEvent failed = pendingEvent(UUID.randomUUID());
        failed.setPayload("failed");
        OutboxEvent blocked = pendingEvent(failed.getAggregateId());
        blocked.setPayload("blocked");
        OutboxEvent otherEntity = pendingEvent(UUID.randomUUID());
        otherEntity.setPayload("other");
        when(outboxEventRepository.lockUnpublished(any(Instant.class), org.mockito.ArgumentMatchers.eq(PageRequest.of(0, 10))))
                .thenReturn(List.of(failed, blocked, otherEntity));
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

        org.mockito.Mockito.verify(kafkaTemplate, org.mockito.Mockito.times(2)).send(any(ProducerRecord.class));
        assertEquals(1, failed.getAttempts());
        assertEquals(0, blocked.getAttempts());
        assertEquals(1, otherEntity.getAttempts());
        assertNotNull(otherEntity.getPublishedAt());
    }

    private static OutboxEvent pendingEvent(UUID aggregateId) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateId(aggregateId);
        event.setEventType("audit.entity-action.v1");
        event.setPayload("{\"eventId\":\"event\"}");
        event.setCreatedAt(Instant.now());
        return event;
    }
}