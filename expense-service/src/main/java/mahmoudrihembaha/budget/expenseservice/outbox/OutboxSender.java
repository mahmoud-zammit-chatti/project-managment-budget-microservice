package mahmoudrihembaha.budget.expenseservice.outbox;

public interface OutboxSender {

    Destination destination();

    // Return only after the destination acknowledges the event.
    void send(OutboxEvent event) throws Exception;
}
