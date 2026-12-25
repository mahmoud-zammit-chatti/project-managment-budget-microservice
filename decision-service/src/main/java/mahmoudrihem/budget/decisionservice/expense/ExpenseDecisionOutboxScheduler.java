package mahmoudrihem.budget.decisionservice.expense;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "decision-service.expense.kafka.publisher-enabled", havingValue = "true", matchIfMissing = true)
public class ExpenseDecisionOutboxScheduler {
    private final ExpenseDecisionOutboxDispatcher dispatcher;

    public ExpenseDecisionOutboxScheduler(ExpenseDecisionOutboxDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "${decision-service.expense.kafka.poll-interval-ms}")
    public void publishPendingEvents() {
        dispatcher.publishBatch();
    }
}
