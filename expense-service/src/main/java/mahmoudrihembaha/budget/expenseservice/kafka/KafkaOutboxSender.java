package mahmoudrihembaha.budget.expenseservice.kafka;

import mahmoudrihembaha.budget.expenseservice.outbox.*;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.TimeUnit;

@Component
public class KafkaOutboxSender implements OutboxSender {

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final ExpenseRepository expenses;

    public KafkaOutboxSender(KafkaTemplate<String, String> kafka, ObjectMapper mapper, ExpenseRepository expenses) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.expenses = expenses;
    }

    @Override
    public Destination destination() { return Destination.KAFKA; }

    @Override
    public void send(OutboxEvent event) throws Exception {
        String payload = event.getPayload();
        ExpenseEvent body = mapper.readValue(payload, ExpenseEvent.class);
        // Enrich events queued before Kafka integration was added.
        if (body.employeeId() == null || body.correlationId() == null) {
            var expense = expenses.findById(event.getRequestId()).orElseThrow();
            body = new ExpenseEvent(body.eventId(), body.requestId(), expense.getProjectId(), body.allocationId(),
                body.eventType(), body.amount(), body.currency(), body.timestamp(), body.actorId(),
                expense.getEmployeeId(), expense.getTitle(), expense.getReason(), expense.getRequestedAmount(),
                body.requestId(), 1);
            payload = mapper.writeValueAsString(body);
        }
        kafka.send(KafkaTopics.outgoing(event.getEventType()), event.getRequestId().toString(), payload)
            .get(10, TimeUnit.SECONDS);
    }
}
