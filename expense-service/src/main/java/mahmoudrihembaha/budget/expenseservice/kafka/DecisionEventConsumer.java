package mahmoudrihembaha.budget.expenseservice.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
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
        KafkaTopics.DECISIONS, KafkaTopics.APPROVED, KafkaTopics.REJECTED,
        KafkaTopics.ALLOCATION_CREATED, KafkaTopics.ALLOCATION_EXPIRED, KafkaTopics.UNUSED_RELEASED
    })
    public void consume(ConsumerRecord<String, String> record) {
        DecisionEvent event;
        try {
            event = mapper.readValue(record.value(), DecisionEvent.class);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid decision event JSON", exception);
        }
        if (event.requestId() == null || record.key() == null
                || !record.key().equals(event.requestId().toString())) {
            throw new IllegalArgumentException("Decision event Kafka key must match the request ID");
        }
        service.process(record.topic(), event);
    }
}