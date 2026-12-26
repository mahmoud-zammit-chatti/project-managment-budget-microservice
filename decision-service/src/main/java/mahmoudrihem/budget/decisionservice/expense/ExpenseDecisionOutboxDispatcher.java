package mahmoudrihem.budget.decisionservice.expense;

import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import mahmoudrihem.budget.decisionservice.outbox.OutboxRetryBackoff;

@Service
public class ExpenseDecisionOutboxDispatcher {
    private static final Logger logger = LoggerFactory.getLogger(ExpenseDecisionOutboxDispatcher.class);
    private static final int MAX_ERROR_LENGTH = 2000;

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;
    private final int batchSize;
    private final long publishTimeoutMillis;
    private final long retryInitialDelayMillis;
    private final long retryMaxDelayMillis;

    public ExpenseDecisionOutboxDispatcher(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${decision-service.expense.kafka.decision-topic}") String topic,
            @Value("${decision-service.expense.kafka.batch-size}") int batchSize,
            @Value("${decision-service.expense.kafka.publish-timeout-ms}") long publishTimeoutMillis,
            @Value("${decision-service.expense.kafka.retry-initial-delay-ms}") long retryInitialDelayMillis,
            @Value("${decision-service.expense.kafka.retry-max-delay-ms}") long retryMaxDelayMillis
    ) {
        if (retryInitialDelayMillis <= 0 || retryMaxDelayMillis < retryInitialDelayMillis) {
            throw new IllegalArgumentException("Outbox retry delays must be positive and maximum must be at least initial");
        }
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.batchSize = batchSize;
        this.publishTimeoutMillis = publishTimeoutMillis;
        this.retryInitialDelayMillis = retryInitialDelayMillis;
        this.retryMaxDelayMillis = retryMaxDelayMillis;
    }

    @Transactional
    public void publishBatch() {
        Instant now = Instant.now();
        List<OutboxEvent> events = outboxEventRepository.lockUnpublishedByEventTypes(List.of(
                ExpenseDecisionOutboxPublisher.EVENT_TYPE,
                ExpenseDecisionOutboxPublisher.APPROVED_EVENT_TYPE,
                ExpenseAllocationOutboxPublisher.ALLOCATION_EXPIRED_EVENT_TYPE,
                ExpenseAllocationOutboxPublisher.SPENDING_UPDATE_REJECTED_EVENT_TYPE,
                ExpenseAllocationOutboxPublisher.FINAL_AMOUNT_APPROVED_EVENT_TYPE,
                ExpenseAllocationOutboxPublisher.FINAL_AMOUNT_REJECTED_EVENT_TYPE,
                ExpenseAllocationOutboxPublisher.ADDITIONAL_FUNDING_APPROVED_EVENT_TYPE,
                ExpenseAllocationOutboxPublisher.ADDITIONAL_FUNDING_REJECTED_EVENT_TYPE
        ), now, PageRequest.of(0, batchSize));
        Set<java.util.UUID> blockedAggregates = new HashSet<>();
        for (OutboxEvent event : events) {
            if (blockedAggregates.contains(event.getAggregateId())) {
                continue;
            }
            event.setAttempts(event.getAttempts() + 1);
            Instant attemptedAt = Instant.now();
            event.setLastAttemptAt(attemptedAt);
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(
                        topic, null, event.getCreatedAt().toEpochMilli(), event.getAggregateId().toString(), event.getPayload()
                );
                record.headers().add(new RecordHeader("event-type", event.getEventType().getBytes(StandardCharsets.UTF_8)));
                record.headers().add(new RecordHeader("content-type", "application/json".getBytes(StandardCharsets.UTF_8)));
                kafkaTemplate.send(record).get(publishTimeoutMillis, TimeUnit.MILLISECONDS);
                event.setPublishedAt(Instant.now());
                event.setNextAttemptAt(null);
                event.setLastError(null);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                recordFailure(event, exception, attemptedAt);
                blockedAggregates.add(event.getAggregateId());
                logger.warn("Interrupted while publishing Decision outcome {}", event.getId(), exception);
                break;
            } catch (Exception exception) {
                recordFailure(event, exception, attemptedAt);
                blockedAggregates.add(event.getAggregateId());
                logger.warn("Could not publish Decision outcome {}", event.getId(), exception);
            }
        }
    }

    private void recordFailure(OutboxEvent event, Exception exception, Instant attemptedAt) {
        String message = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
        event.setLastError(message.substring(0, Math.min(message.length(), MAX_ERROR_LENGTH)));
        event.setNextAttemptAt(OutboxRetryBackoff.nextAttemptAt(
                event.getAttempts(), attemptedAt, retryInitialDelayMillis, retryMaxDelayMillis));
    }
}