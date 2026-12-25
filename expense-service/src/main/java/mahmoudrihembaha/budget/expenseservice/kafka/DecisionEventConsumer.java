package mahmoudrihembaha.budget.expenseservice.kafka;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class DecisionEventConsumer {

    private final ObjectMapper mapper;
    private final DecisionEventService service;

    public DecisionEventConsumer(ObjectMapper mapper, DecisionEventService service) {
        this.mapper = mapper;
        this.service = service;
    }

    @KafkaListener(topics = {
        KafkaTopics.APPROVED, KafkaTopics.REJECTED, KafkaTopics.ALLOCATION_CREATED,
        KafkaTopics.ALLOCATION_EXPIRED, KafkaTopics.UNUSED_RELEASED
    })
    public void consume(String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic) {
        DecisionEvent event;
        try {
            event = mapper.readValue(payload, DecisionEvent.class);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid decision event JSON", exception);
        }
        service.process(topic, event);
    }
}
