package mahmoudrihembaha.budget.expenseservice.outbox;

import mahmoudrihembaha.budget.expenseservice.entity.Expense;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class OutboxWriter {

    private final OutboxRepository repository;
    private final ObjectMapper mapper;

    public OutboxWriter(OutboxRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(Expense expense, EventType type, BigDecimal amount, String actorId) {
        append(expense, type, amount, actorId, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(Expense expense, EventType type, BigDecimal amount, String actorId, UUID submissionId) {
        if (type == EventType.SPENDING_FINALIZED && submissionId == null) {
            throw new IllegalArgumentException("Final spending events require a submission ID");
        }
        ExpenseEvent event = new ExpenseEvent(UUID.randomUUID(), expense.getRequestId(),
            expense.getProjectId(), expense.getAllocationId(), type, amount,
            expense.getCurrency(), Instant.now(), actorId, expense.getEmployeeId(), expense.getTitle(),
            expense.getReason(), expense.getRequestedAmount(), expense.getRequestId(), 1, submissionId);
        repository.save(new OutboxEvent(event, mapper.writeValueAsString(event)));
    }
}