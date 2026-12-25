package mahmoudrihembaha.budget.expenseservice.grpc;

import mahmoudrihembaha.budget.expenseservice.outbox.Destination;
import mahmoudrihembaha.budget.expenseservice.outbox.ExpenseEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxSender;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class AuditOutboxSender implements OutboxSender {

    private final AuditGrpcClient client;
    private final ObjectMapper mapper;

    public AuditOutboxSender(AuditGrpcClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    @Override
    public Destination destination() { return Destination.AUDIT; }

    @Override
    public void send(OutboxEvent event) {
        ExpenseEvent payload = mapper.readValue(event.getPayload(), ExpenseEvent.class);
        client.record(payload);
    }
}
