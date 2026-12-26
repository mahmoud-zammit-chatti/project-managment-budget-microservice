package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.security.DecisionActorPrincipal;
import mahmoudrihem.budget.decisionservice.service.dto.ApproveReviewRequest;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.admin.auto-create=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "decision-service.expense.kafka.consumer-enabled=true",
        "decision-service.expense.kafka.allocation-consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=true",
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.ai.grpc.dispatch-enabled=false",
        "decision-service.allocation.deadline.enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RUN_KAFKA_TESTS", matches = "true")
class DecisionExpenseKafkaIntegrationTests {
    private static final String CONSUMER_GROUP = "decision-expense-kafka-test-" + UUID.randomUUID();
    private static final String SUBMISSION_TOPIC = "expense.request.submitted.v1";
    private static final String DECISION_TOPIC = "expense.decisions.v1";
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Autowired private MockMvc mockMvc;
    @Autowired private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired private BudgetRepository budgetRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ReviewRepository reviewRepository;
    @Value("${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}") private String bootstrapServers;

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("decision-service.expense.kafka.consumer-group", () -> CONSUMER_GROUP);
    }

    @Test
    void consumesExpenseSubmissionAndPublishesManagerApprovalOverKafka() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        Budget budget = createBudget(projectId);
        Category category = createCategory(budget);
        DecisionActorPrincipal manager = new TestDecisionActorPrincipal(
                UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(projectId));

        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "decision-outcome-test-" + UUID.randomUUID(),
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest"))) {
            consumer.subscribe(List.of(DECISION_TOPIC));
            await(() -> {
                consumer.poll(Duration.ofMillis(500));
                return !consumer.assignment().isEmpty();
            });

            ExpenseSubmissionWireEvent wireEvent = new ExpenseSubmissionWireEvent(
                    UUID.randomUUID(), requestId, projectId, null, "expense.request.submitted.v1",
                    new BigDecimal("125.50"), "USD", Instant.now(), employeeId.toString(), employeeId.toString(),
                    "Travel", "Customer visit", new BigDecimal("125.50"), correlationId, 1, null);
            kafkaTemplate.send(SUBMISSION_TOPIC, requestId.toString(),
                    objectMapper.writeValueAsString(wireEvent)).get(15, TimeUnit.SECONDS);

            await(() -> reviewRepository.findByRequestId(requestId).isPresent());
            var review = reviewRepository.findByRequestId(requestId).orElseThrow();
            mockMvc.perform(post("/api/v1/reviews/{reviewId}/approve", review.getId())
                            .principal(manager)
                            .header("X-Correlation-Id", correlationId.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ApproveReviewRequest(
                                    category.getId(), Instant.now().plusSeconds(3600)))))
                    .andExpect(status().isOk());

            JsonNode decision = awaitDecision(consumer, requestId);
            assertEquals("expense.request.approved.v1", decision.path("eventType").asText());
            assertEquals(requestId.toString(), decision.path("requestId").asText());
            assertEquals(employeeId.toString(), decision.path("employeeId").asText());
            assertEquals(correlationId.toString(), decision.path("correlationId").asText());
            assertNotNull(UUID.fromString(decision.path("allocationId").asText()));
        }
    }

    private JsonNode awaitDecision(KafkaConsumer<String, String> consumer, UUID requestId) throws Exception {
        Instant deadline = Instant.now().plusSeconds(45);
        while (Instant.now().isBefore(deadline)) {
            var records = consumer.poll(Duration.ofMillis(500));
            for (var record : records) {
                if (requestId.toString().equals(record.key())) {
                    return objectMapper.readTree(record.value());
                }
            }
        }
        throw new AssertionError("Timed out waiting for the Decision approval event");
    }

    private static void await(CheckedCondition condition) throws Exception {
        Instant deadline = Instant.now().plusSeconds(45);
        while (Instant.now().isBefore(deadline)) {
            if (condition.get()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Timed out waiting for Kafka processing");
    }

    private Budget createBudget(UUID projectId) {
        Instant now = Instant.now();
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(projectId);
        budget.setCurrency("USD");
        budget.setTotalAmount(new BigDecimal("5000.00"));
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);
        return budgetRepository.saveAndFlush(budget);
    }

    private Category createCategory(Budget budget) {
        Instant now = Instant.now();
        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budget);
        category.setName("Kafka integration " + UUID.randomUUID());
        category.setLimitAmount(new BigDecimal("1000.00"));
        category.setArchived(false);
        category.setCreatedAt(now);
        category.setUpdatedAt(now);
        return categoryRepository.saveAndFlush(category);
    }

    private record ExpenseSubmissionWireEvent(
            UUID eventId,
            UUID requestId,
            UUID projectId,
            UUID allocationId,
            String eventType,
            BigDecimal amount,
            String currency,
            Instant occurredAt,
            String actorId,
            String employeeId,
            String title,
            String reason,
            BigDecimal requestedAmount,
            UUID correlationId,
            int eventVersion,
            UUID submissionId
    ) { }

    private record TestDecisionActorPrincipal(UUID actorId, BudgetRole role, Set<UUID> assignedProjectIds)
            implements DecisionActorPrincipal { }

    @FunctionalInterface
    private interface CheckedCondition {
        boolean get() throws Exception;
    }
}