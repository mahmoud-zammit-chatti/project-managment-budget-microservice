package mahmoudrihembaha.budget.expenseservice.kafka;

import jakarta.persistence.EntityManager;
import mahmoudrihembaha.budget.expenseservice.exception.ExpenseNotFound;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxWriter;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DecisionEventService {

    private final ExpenseRepository expenses;
    private final ProcessedEventRepository processed;
    private final EntityManager entityManager;
    private final OutboxWriter outbox;

    public DecisionEventService(ExpenseRepository expenses, ProcessedEventRepository processed,
                                EntityManager entityManager, OutboxWriter outbox) {
        this.expenses = expenses;
        this.processed = processed;
        this.entityManager = entityManager;
        this.outbox = outbox;
    }

    @Transactional
    public void process(String topic, DecisionEvent event) {
        if (event == null || event.eventId() == null || event.requestId() == null
            || event.projectId() == null || event.timestamp() == null
            || event.actorId() == null || event.actorId().isBlank()
            || event.eventType() != KafkaTopics.incomingType(topic)) {
            throw new IllegalArgumentException("Invalid decision event");
        }
        if (processed.existsById(event.eventId())) {
            return;
        }
        var expense = expenses.findById(event.requestId())
            .orElseThrow(() -> new ExpenseNotFound(event.requestId()));
        if (!event.projectId().equals(expense.getProjectId())) {
            throw new IllegalArgumentException("Project does not match the expense");
        }
        if ((event.eventType() == EventType.ALLOCATION_EXPIRED
            || event.eventType() == EventType.UNUSED_AMOUNT_RELEASED)
            && expense.getAllocationId() == null) {
            throw new DecisionEventNotReady();
        }
        switch (event.eventType()) {
            case EXPENSE_APPROVED -> expense.recordApproval();
            case EXPENSE_REJECTED -> expense.recordRejection();
            case ALLOCATION_CREATED -> {
                requireCurrency(expense.getCurrency(), event.currency());
                expense.recordAllocation(event.allocationId(), event.amount(), event.deadline());
            }
            case ALLOCATION_EXPIRED -> expense.recordExpiration(event.allocationId());
            case UNUSED_AMOUNT_RELEASED -> {
                expense.requireAllocation(event.allocationId());
                requireCurrency(expense.getCurrency(), event.currency());
                if (event.amount() == null || event.amount().signum() < 0 || event.amount().scale() > 3
                    || event.amount().precision() - event.amount().scale() > 16) {
                    throw new IllegalArgumentException("Invalid released amount");
                }
                // Decision Service owns the release and budget balance.
            }
            default -> throw new IllegalArgumentException("Unsupported decision event");
        }
        entityManager.persist(new ProcessedEvent(event.eventId(), event.requestId()));
        outbox.append(expense, event.eventType(), event.amount(), event.actorId());
        // A concurrent duplicate fails the unique key and is safe to retry.
        entityManager.flush();
    }

    private void requireCurrency(String expected, String received) {
        if (!expected.equals(received)) {
            throw new IllegalArgumentException("Currency does not match the expense");
        }
    }
}

