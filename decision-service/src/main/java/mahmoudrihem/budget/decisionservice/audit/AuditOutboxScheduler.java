package mahmoudrihem.budget.decisionservice.audit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "decision-service.audit.kafka.publisher-enabled", havingValue = "true", matchIfMissing = true)
public class AuditOutboxScheduler {
    private final AuditOutboxDispatcher dispatcher;

    public AuditOutboxScheduler(AuditOutboxDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "${decision-service.audit.kafka.poll-interval-ms}")
    public void publishPendingEvents() {
        dispatcher.publishBatch();
    }
}