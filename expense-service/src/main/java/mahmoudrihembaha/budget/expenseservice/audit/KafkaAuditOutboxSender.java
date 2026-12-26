package mahmoudrihembaha.budget.expenseservice.audit;

import mahmoudrihembaha.budget.expenseservice.outbox.Destination;
import mahmoudrihembaha.budget.expenseservice.outbox.ExpenseEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxSender;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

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
        AuditKafkaEvent auditEvent = toAuditEvent(body);
        final String message = mapper.writeValueAsString(auditEvent);
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, event.getRequestId().toString(), message);
        record.headers().add(new RecordHeader("event-type", "audit.entity-action.v1".getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("content-type", "application/json".getBytes(StandardCharsets.UTF_8)));
        // Wait only for the Kafka broker acknowledgment in the Outbox worker.
        resilience.execute(() -> kafka.send(record));
    }

    private static AuditKafkaEvent toAuditEvent(ExpenseEvent event) {
        String actor = event.actorId();
        UUID actorId = parseActorId(actor);
        String actorRole = actorId == null ? "SYSTEM"
                : actor.equals(event.employeeId()) ? "EMPLOYEE" : "PROJECT_MANAGER";
        Map<String, String> details = new LinkedHashMap<>();
        details.put("requestId", event.requestId().toString());
        if (event.employeeId() != null) details.put("employeeId", event.employeeId());
        if (event.amount() != null) details.put("amount", event.amount().toPlainString());
        if (event.currency() != null) details.put("currency", event.currency());
        if (event.allocationId() != null) details.put("allocationId", event.allocationId().toString());
        if (event.submissionId() != null) details.put("submissionId", event.submissionId().toString());
        return new AuditKafkaEvent(event.eventId(), "audit.entity-action.v1", 1, "EXPENSE_REQUEST",
                event.requestId().toString(), event.eventType().wireType(), event.projectId(), actorId,
                actorRole, event.timestamp(), event.correlationId(), details);
    }

    private static UUID parseActorId(String actorId) {
        try {
            return actorId == null ? null : UUID.fromString(actorId);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
