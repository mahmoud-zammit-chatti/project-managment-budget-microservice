package mahmoudrihembaha.budget.expenseservice.kafka;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.ObjectMapper;

@Service
public class DeferredDecisionEventReplayer {
    private final DeferredDecisionEventRepository deferredEvents;
    private final DecisionEventService decisionEvents;
    private final ObjectMapper mapper;

    public DeferredDecisionEventReplayer(DeferredDecisionEventRepository deferredEvents,
                                         DecisionEventService decisionEvents, ObjectMapper mapper) {
        this.deferredEvents = deferredEvents;
        this.decisionEvents = decisionEvents;
        this.mapper = mapper;
    }

    @Transactional
    public void replay(UUID eventId) {
        DeferredDecisionEvent deferred = deferredEvents.lockByEventId(eventId).orElse(null);
        if (deferred == null || !deferred.isDue(Instant.now())) {
            return;
        }
        DecisionEvent event;
        try {
            event = mapper.readValue(deferred.getPayload(), DecisionEvent.class);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Could not deserialize deferred decision event " + eventId, exception);
        }
        decisionEvents.process(deferred.getTopic(), event);
    }
}