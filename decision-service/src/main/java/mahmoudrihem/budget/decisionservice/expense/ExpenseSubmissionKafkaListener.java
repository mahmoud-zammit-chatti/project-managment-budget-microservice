package mahmoudrihem.budget.decisionservice.expense;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@ConditionalOnProperty(name = "decision-service.expense.kafka.consumer-enabled", havingValue = "true", matchIfMissing = true)
public class ExpenseSubmissionKafkaListener {
    private static final Logger logger = LoggerFactory.getLogger(ExpenseSubmissionKafkaListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final ExpenseSubmissionIntakeService intakeService;

    public ExpenseSubmissionKafkaListener(ExpenseSubmissionIntakeService intakeService) {
        this.intakeService = intakeService;
    }

    @KafkaListener(
            topics = "${decision-service.expense.kafka.submission-topic}",
            groupId = "${decision-service.expense.kafka.consumer-group}",
            containerFactory = "expenseSubmissionKafkaListenerContainerFactory"
    )
    public void consume(ConsumerRecord<String, String> record) {
        ExpenseSubmissionEvent event = deserialize(record.value());
        if (record.key() == null || !record.key().equals(event.requestId().toString())) {
            throw new IllegalArgumentException("Expense submission Kafka key must equal the original request ID");
        }
        ExpenseSubmissionResult result = intakeService.handle(event);
        logger.debug("Handled expense submission event {} with result {}", event.eventId(), result);
    }

    private ExpenseSubmissionEvent deserialize(String payload) {
        try {
            return objectMapper.readValue(payload, ExpenseSubmissionEvent.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Could not deserialize expense submission event", exception);
        }
    }
}
