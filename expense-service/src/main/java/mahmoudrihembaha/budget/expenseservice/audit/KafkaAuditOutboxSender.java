package mahmoudrihembaha.budget.expenseservice.audit;

import mahmoudrihembaha.budget.expenseservice.outbox.Destination;
import mahmoudrihembaha.budget.expenseservice.outbox.ExpenseEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxSender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class KafkaAuditOutboxSender implements OutboxSender {

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final AuditResilience resilience;
    private final String topic;

    public KafkaAuditOutboxSender(KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                                  AuditResilience resilience, @Value("${audit.kafka.topic}") String topic) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.resilience = resilience;
        this.topic = topic;
    }

    @Override
    public Destination destination() { return Destination.AUDIT; }

    @Override
    public void send(OutboxEvent event) {
        String payload = event.getPayload();
        ExpenseEvent body = mapper.readValue(payload, ExpenseEvent.class);
        // Older queued events may predate the schema version field.
        if (body.schemaVersion() < 1) {
            body = new ExpenseEvent(body.eventId(), body.requestId(), body.projectId(), body.allocationId(),
                body.eventType(), body.amount(), body.currency(), body.timestamp(), body.actorId(),
                body.employeeId(), body.title(), body.reason(), body.requestedAmount(), body.correlationId(), 1);
            payload = mapper.writeValueAsString(body);
        }
        final String message = payload;
        // Wait only for the Kafka broker acknowledgment in the Outbox worker.
        resilience.execute(() -> kafka.send(topic, event.getRequestId().toString(), message));
    }
}
