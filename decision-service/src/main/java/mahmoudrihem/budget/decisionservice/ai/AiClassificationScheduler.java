package mahmoudrihem.budget.decisionservice.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "decision-service.ai.grpc.dispatch-enabled", havingValue = "true", matchIfMissing = true)
public class AiClassificationScheduler {
    private final AiClassificationDispatcher dispatcher;

    public AiClassificationScheduler(AiClassificationDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "${decision-service.ai.grpc.poll-interval-ms:1000}")
    public void dispatchPendingWork() {
        dispatcher.dispatchDueBatch();
    }
}
