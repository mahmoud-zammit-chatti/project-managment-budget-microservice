package mahmoudrihem.budget.decisionservice.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
public class KafkaBudgetAuditPublisher implements BudgetAuditPublisher {
    private static final String EVENT_TYPE = "audit.entity-action.v1";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public KafkaBudgetAuditPublisher(OutboxEventRepository outboxEventRepository) {
        this.outboxEventRepository = outboxEventRepository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(BudgetAuditRecord record) {
        AuditKafkaEvent event = new AuditKafkaEvent(
                record.eventId(), EVENT_TYPE, 1, record.entityType(), record.entityId(), record.action(),
                record.projectId(), record.actorId(), record.actorRole().name(), record.occurredAt(),
                record.correlationId(), record.details()
        );

        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(record.eventId());
        outboxEvent.setEventType(EVENT_TYPE);
        outboxEvent.setAggregateId(aggregateId(record));
        outboxEvent.setPayload(serialize(event));
        outboxEvent.setCreatedAt(Instant.now());
        outboxEventRepository.save(outboxEvent);
    }

    private String serialize(AuditKafkaEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize audit event " + event.eventId(), exception);
        }
    }

    private static UUID aggregateId(BudgetAuditRecord record) {
        return record.entityId().isBlank() ? record.actorId() : UUID.fromString(record.entityId());
    }
}