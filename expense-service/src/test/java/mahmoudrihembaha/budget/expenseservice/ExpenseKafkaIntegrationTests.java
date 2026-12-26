package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.audit.AuditKafkaEvent;
import mahmoudrihembaha.budget.expenseservice.audit.KafkaAuditOutboxSender;
import mahmoudrihembaha.budget.expenseservice.entity.ExpenseStatus;
import mahmoudrihembaha.budget.expenseservice.kafka.*;
import mahmoudrihembaha.budget.expenseservice.outbox.*;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=true",
    "spring.kafka.admin.auto-create=true",
    "spring.kafka.consumer.auto-offset-reset=latest"
})
@ActiveProfiles("postgres-test")
@EnabledIfEnvironmentVariable(named = "RUN_KAFKA_TESTS", matches = "true")
class ExpenseKafkaIntegrationTests {

    private static final String GROUP = "expense-kafka-test-" + UUID.randomUUID();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.consumer.group-id", () -> GROUP);
    }

    @Autowired private ExpenseService service;
    @Autowired private ExpenseRepository expenses;
    @Autowired private OutboxRepository outbox;
    @Autowired private OutboxDeliveryWorker worker;
    @Autowired private KafkaOutboxSender sender;
    @Autowired private KafkaAuditOutboxSender auditSender;
    @Autowired private KafkaTemplate<String, String> kafka;
    @Autowired private KafkaListenerEndpointRegistry listeners;
    @Autowired private DecisionEventService decisions;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private ObjectMapper mapper;
    @Autowired private TransactionTemplate transactions;
    @Value("${spring.kafka.bootstrap-servers}") private String bootstrap;
    @Value("${audit.kafka.topic}") private String auditTopic;

    @Test
    void publishesAuditToDedicatedTopicWithoutAnAuditService() throws Exception {
        UUID employeeId = UUID.randomUUID();
        var expense = service.create(new CreateExpenseRequest(UUID.randomUUID(), "Training",
            "Conference", new BigDecimal("12.345"), "TND"), employeeId);
        UUID requestId = expense.requestId();
        try {
            var event = outbox.findByRequestId(requestId).getFirst();
            try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "audit-test-" + UUID.randomUUID(),
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
                var partitions = List.of(new TopicPartition(auditTopic, 0), new TopicPartition(auditTopic, 1),
                    new TopicPartition(auditTopic, 2));
                consumer.assign(partitions);
                consumer.seekToEnd(partitions);
                for (var partition : partitions) { consumer.position(partition); }
                worker.deliver(event.getEventId(), auditSender);
                var delivered = outbox.findById(event.getEventId()).orElseThrow();
                assertThat(delivered.getAuditStatus()).isEqualTo(DeliveryStatus.DELIVERED);
                assertThat(delivered.getKafkaStatus()).isEqualTo(DeliveryStatus.PENDING);
                boolean found = false;
                Instant until = Instant.now().plusSeconds(20);
                while (!found && Instant.now().isBefore(until)) {
                    for (var message : consumer.poll(Duration.ofMillis(500))) {
                        if (requestId.toString().equals(message.key())) {
                            var body = mapper.readValue(message.value(), AuditKafkaEvent.class);
                            assertThat(body.eventId()).isEqualTo(event.getEventId());
                            assertThat(body.eventType()).isEqualTo("audit.entity-action.v1");
                            assertThat(body.details()).containsEntry("amount", "12.345");
                            assertThat(body.actorId()).isEqualTo(employeeId);
                            found = true;
                        }
                    }
                }
                assertThat(found).isTrue();
            }
        } finally {
            transactions.executeWithoutResult(tx -> {
                outbox.deleteAll(outbox.findByRequestId(requestId));
                expenses.deleteById(requestId);
            });
        }
    }

    @Test
    void publishesAndConsumesDecisionEventsIdempotently() throws Exception {
        await(() -> listeners.getListenerContainers().stream().anyMatch(container ->
            container.getAssignedPartitions() != null && !container.getAssignedPartitions().isEmpty()));

        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        var expense = service.create(new CreateExpenseRequest(projectId, "Travel",
            "Work trip", new BigDecimal("100"), "TND"), employeeId);
        UUID requestId = expense.requestId();
        UUID approvalId = UUID.randomUUID();
        try {
            var created = outbox.findByRequestId(requestId).getFirst();
            try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "outgoing-test-" + UUID.randomUUID(),
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
                var partitions = List.of(new TopicPartition(KafkaTopics.SUBMITTED, 0),
                    new TopicPartition(KafkaTopics.SUBMITTED, 1), new TopicPartition(KafkaTopics.SUBMITTED, 2));
                consumer.assign(partitions);
                consumer.seekToEnd(partitions);
                for (var partition : partitions) { consumer.position(partition); }
                worker.deliver(created.getEventId(), sender);
                boolean found = false;
                Instant until = Instant.now().plusSeconds(20);
                while (!found && Instant.now().isBefore(until)) {
                    for (var message : consumer.poll(Duration.ofMillis(500))) {
                        if (requestId.toString().equals(message.key())) {
                            var body = mapper.readValue(message.value(), ExpenseEvent.class);
                            assertThat(body.projectId()).isEqualTo(projectId);
                            assertThat(body.title()).isEqualTo("Travel");
                            found = true;
                        }
                    }
                }
                assertThat(found).isTrue();
            }

            var approval = approvalEvent(approvalId, requestId, projectId, employeeId, UUID.randomUUID(),
                new BigDecimal("100"));
            send(KafkaTopics.DECISIONS, requestId, approval);
            await(() -> expenses.findById(requestId).orElseThrow().getStatus() == ExpenseStatus.ALLOCATED);
            decisions.process(KafkaTopics.DECISIONS, approval);
            assertThat(outbox.findByRequestId(requestId)).hasSize(2);
            assertThat(processed.existsById(approvalId)).isTrue();
        } finally {
            transactions.executeWithoutResult(tx -> {
                outbox.deleteAll(outbox.findByRequestId(requestId));
                processed.deleteAllById(List.of(approvalId));
                expenses.deleteById(requestId);
            });
        }
    }

    private void send(String topic, UUID requestId, DecisionEvent event) throws Exception {
        kafka.send(topic, requestId.toString(), mapper.writeValueAsString(event)).get(15, TimeUnit.SECONDS);
    }

    @Test
    void consumesAcceptedAndRejectedRequestsFromKafka() throws Exception {
        await(() -> listeners.getListenerContainers().stream().anyMatch(container ->
            container.getAssignedPartitions() != null && !container.getAssignedPartitions().isEmpty()));
        UUID project = UUID.randomUUID();
        UUID acceptedEmployee = UUID.randomUUID();
        UUID rejectedEmployee = UUID.randomUUID();
        UUID accepted = service.create(new CreateExpenseRequest(project, "Training",
            "Conference", BigDecimal.TEN, "TND"), acceptedEmployee).requestId();
        UUID rejected = service.create(new CreateExpenseRequest(project, "Travel",
            "Trip", BigDecimal.TEN, "TND"), rejectedEmployee).requestId();
        var eventIds = List.of(UUID.randomUUID(), UUID.randomUUID());
        try {
            send(KafkaTopics.DECISIONS, accepted, approvalEvent(eventIds.get(0), accepted, project,
                acceptedEmployee, UUID.randomUUID(), BigDecimal.TEN));
            send(KafkaTopics.DECISIONS, rejected, rejectionEvent(eventIds.get(1), rejected, project, rejectedEmployee));
            await(() -> expenses.findById(accepted).orElseThrow().getStatus() == ExpenseStatus.ALLOCATED);
            await(() -> expenses.findById(rejected).orElseThrow().getStatus() == ExpenseStatus.REJECTED);
        } finally {
            transactions.executeWithoutResult(tx -> {
                outbox.deleteAll(outbox.findByRequestId(accepted));
                outbox.deleteAll(outbox.findByRequestId(rejected));
                processed.deleteAllById(eventIds);
                expenses.deleteAllById(List.of(accepted, rejected));
            });
        }
    }

    private static DecisionEvent approvalEvent(UUID eventId, UUID requestId, UUID projectId, UUID employeeId,
                                               UUID allocationId, BigDecimal amount) {
        return new DecisionEvent(eventId, "expense.request.approved.v1", 1, requestId, employeeId, projectId,
            "APPROVED", null, null, UUID.randomUUID(), allocationId, null, amount, null, null, null, null,
            "TND", Instant.now().plusSeconds(3600), UUID.randomUUID(), Instant.now(), "decision-service");
    }

    private static DecisionEvent rejectionEvent(UUID eventId, UUID requestId, UUID projectId, UUID employeeId) {
        return new DecisionEvent(eventId, "expense.request.rejected.v1", 1, requestId, employeeId, projectId,
            "REJECTED", "MANAGER_REJECTED", "Request not approved", null, null, null, null, null, null, null,
            null, "TND", null, UUID.randomUUID(), Instant.now(), "decision-service");
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        Instant deadline = Instant.now().plusSeconds(45);
        while (Instant.now().isBefore(deadline)) {
            if (condition.call()) { return; }
            Thread.sleep(200);
        }
        throw new AssertionError("Timed out waiting for Kafka processing");
    }
}
