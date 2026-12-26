package mahmoudrihembaha.budget.expenseservice.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@ConditionalOnProperty(name = "decision-events.replay-enabled", havingValue = "true", matchIfMissing = true)
public class DeferredDecisionEventReplayWorker {
    private static final Logger logger = LoggerFactory.getLogger(DeferredDecisionEventReplayWorker.class);

    private final DeferredDecisionEventRepository deferredEvents;
    private final DeferredDecisionEventReplayer replayer;

    public DeferredDecisionEventReplayWorker(DeferredDecisionEventRepository deferredEvents,
                                             DeferredDecisionEventReplayer replayer) {
        this.deferredEvents = deferredEvents;
        this.replayer = replayer;
    }

    @Scheduled(fixedDelayString = "${decision-events.replay-poll-delay-ms:5000}")
    public void replayDueEvents() {
        for (var eventId : deferredEvents.findDueEventIds(Instant.now(), PageRequest.of(0, 50))) {
            try {
                replayer.replay(eventId);
            } catch (RuntimeException exception) {
                logger.warn("Could not replay deferred Decision event {}", eventId, exception);
            }
        }
    }
}