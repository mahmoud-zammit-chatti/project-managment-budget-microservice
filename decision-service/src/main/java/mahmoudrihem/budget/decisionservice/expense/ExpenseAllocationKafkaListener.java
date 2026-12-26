package mahmoudrihem.budget.decisionservice.expense;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "decision-service.expense.kafka.allocation-consumer-enabled", havingValue = "true", matchIfMissing = true)
public class ExpenseAllocationKafkaListener {
    private static final Logger logger = LoggerFactory.getLogger(ExpenseAllocationKafkaListener.class);

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final ExpenseAllocationIntakeService intakeService;

    public ExpenseAllocationKafkaListener(ExpenseAllocationIntakeService intakeService) {
        this.intakeService = intakeService;
    }

    @KafkaListener(
            topics = "${decision-service.expense.kafka.allocation-topic}",
            groupId = "${decision-service.expense.kafka.allocation-consumer-group}",
            containerFactory = "expenseAllocationKafkaListenerContainerFactory"
    )
    public void consume(ConsumerRecord<String, String> record) {
        JsonNode header = parseHeader(record.value());
        String eventType = header.path("eventType").asText();
        switch (eventType) {
            case ExpenseAllocationIntakeService.SPENDING_UPDATE_EVENT_TYPE -> {
                ExpenseSpendingUpdateEvent event = deserialize(record.value(), ExpenseSpendingUpdateEvent.class);
                validateKey(record.key(), event.requestId());
                intakeService.handleSpendingUpdate(event);
                logger.debug("Handled spending update event {}", event.eventId());
            }
            case ExpenseAllocationIntakeService.FINAL_AMOUNT_SUBMITTED_EVENT_TYPE -> {
                ExpenseFinalAmountSubmittedEvent event = deserialize(record.value(), ExpenseFinalAmountSubmittedEvent.class);
                validateKey(record.key(), event.requestId());
                intakeService.handleFinalAmountSubmission(event);
                logger.debug("Handled final amount event {}", event.eventId());
            }
            case ExpenseAllocationIntakeService.ADDITIONAL_FUNDING_REQUESTED_EVENT_TYPE -> {
                ExpenseAdditionalFundingRequestedEvent event = deserialize(record.value(), ExpenseAdditionalFundingRequestedEvent.class);
                validateKey(record.key(), event.requestId());
                intakeService.handleAdditionalFundingRequest(event);
                logger.debug("Handled additional funding event {}", event.eventId());
            }
            default -> throw new IllegalArgumentException("Unsupported allocation event type: " + eventType);
        }
    }

    private JsonNode parseHeader(String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Could not deserialize allocation event", exception);
        }
    }

    private <T> T deserialize(String payload, Class<T> eventType) {
        try {
            return objectMapper.readValue(payload, eventType);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Could not deserialize allocation event", exception);
        }
    }

    private static void validateKey(String key, java.util.UUID requestId) {
        if (key == null || requestId == null || !key.equals(requestId.toString())) {
            throw new IllegalArgumentException("Expense allocation Kafka key must equal the original request ID");
        }
    }
}
