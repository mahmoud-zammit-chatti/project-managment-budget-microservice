package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.kafka.DecisionEvent;
import mahmoudrihembaha.budget.expenseservice.kafka.DecisionEventConsumer;
import mahmoudrihembaha.budget.expenseservice.kafka.KafkaTopics;
import mahmoudrihembaha.budget.expenseservice.outbox.EventType;
import mahmoudrihembaha.budget.expenseservice.outbox.ExpenseEvent;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxEvent;
import mahmoudrihembaha.budget.expenseservice.kafka.KafkaOutboxSender;
import mahmoudrihembaha.budget.expenseservice.audit.AuditKafkaEvent;
import mahmoudrihembaha.budget.expenseservice.audit.AuditResilience;
import mahmoudrihembaha.budget.expenseservice.audit.KafkaAuditOutboxSender;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class ExpenseKafkaContractTests {
    private static final UUID REQUEST_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID PROJECT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID EMPLOYEE_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID ALLOCATION_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID SUBMISSION_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-02T03:04:05Z");

    @Autowired private ObjectMapper mapper;
    @Autowired private DecisionEventConsumer decisionEventConsumer;

    @Test
    void expenseEventsMatchSharedVersionOneWireFixtures() throws Exception {
        assertMatches("expense-submitted-v1.json", expenseEvent(
            "11111111-1111-4111-8111-111111111111", EventType.EXPENSE_CREATED, null,
            "125.50", null));
        assertMatches("expense-spending-updated-v1.json", expenseEvent(
            "88888888-8888-4888-8888-888888888888", EventType.SPENDING_UPDATED, ALLOCATION_ID,
            "25.25", null));
        assertMatches("expense-final-submitted-v1.json", expenseEvent(
            "99999999-9999-4999-8999-999999999999", EventType.SPENDING_FINALIZED, ALLOCATION_ID,
            "30.50", SUBMISSION_ID));

        assertThat(KafkaTopics.outgoing(EventType.EXPENSE_CREATED)).isEqualTo("expense.request.submitted.v1");
        assertThat(KafkaTopics.outgoing(EventType.SPENDING_UPDATED)).isEqualTo(KafkaTopics.ALLOCATION_EVENTS);
        assertThat(KafkaTopics.outgoing(EventType.SPENDING_FINALIZED)).isEqualTo(KafkaTopics.ALLOCATION_EVENTS);
    }

    @Test
    void decisionEventsDeserializeWithAllocationAndFinalSubmissionIdentifiers() throws Exception {
        DecisionEvent approval = mapper.readValue(fixture("decision-approved-v1.json"), DecisionEvent.class);
        assertThat(approval.eventVersion()).isEqualTo(1);
        assertThat(approval.allocationId()).isEqualTo(ALLOCATION_ID);
        assertThat(approval.employeeId()).isEqualTo(EMPLOYEE_ID);
        assertThat(approval.correlationId()).isEqualTo(REQUEST_ID);
        assertThat(KafkaTopics.incomingType(KafkaTopics.DECISIONS, approval.eventType()))
            .isEqualTo(EventType.EXPENSE_APPROVED);

        DecisionEvent finalOutcome = mapper.readValue(fixture("decision-final-approved-v1.json"), DecisionEvent.class);
        assertThat(finalOutcome.eventVersion()).isEqualTo(1);
        assertThat(finalOutcome.allocationId()).isEqualTo(ALLOCATION_ID);
        assertThat(finalOutcome.submissionId()).isEqualTo(SUBMISSION_ID);
        assertThat(finalOutcome.correlationId()).isEqualTo(REQUEST_ID);
        assertThat(KafkaTopics.INCOMING).contains(KafkaTopics.DECISIONS);
    }

    @Test
    void expenseAuditPublisherUsesSharedVersionedAuditContract() throws Exception {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
            .thenReturn(CompletableFuture.completedFuture(null));
        ExpenseEvent event = expenseEvent("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", EventType.EXPENSE_CREATED,
            null, "125.50", null);
        String payload = mapper.writeValueAsString(event);
        new KafkaAuditOutboxSender(kafka, mapper, AuditResilience.defaults(3000), "audit.events.v1")
            .send(new OutboxEvent(event, payload));

        var records = org.mockito.ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(records.capture());
        ProducerRecord<String, String> record = records.getValue();
        assertThat(record.topic()).isEqualTo("audit.events.v1");
        assertThat(record.key()).isEqualTo(REQUEST_ID.toString());
        assertThat(mapper.readTree(record.value())).isEqualTo(mapper.readTree(fixture("audit-event-v1.json")));
        assertThat(mapper.readValue(record.value(), AuditKafkaEvent.class).eventVersion()).isEqualTo(1);
    }

    @Test
    void decisionConsumerRejectsRecordsKeyedBySomethingOtherThanRequestId() throws Exception {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(KafkaTopics.DECISIONS, 0, 0,
            "not-the-request-id", fixture("decision-approved-v1.json"));

        assertThatThrownBy(() -> decisionEventConsumer.consume(record))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Kafka key");
    }

    @Test
    void expenseOutboxPublishesWithTheRequestIdAsKafkaKey() throws Exception {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        ExpenseEvent event = expenseEvent("11111111-1111-4111-8111-111111111111", EventType.EXPENSE_CREATED,
            null, "125.50", null);
        String payload = mapper.writeValueAsString(event);
        when(kafka.send(anyString(), anyString(), anyString()))
            .thenReturn(CompletableFuture.<SendResult<String, String>>completedFuture(null));

        new KafkaOutboxSender(kafka, mapper, mock(ExpenseRepository.class))
            .send(new OutboxEvent(event, payload));

        verify(kafka).send(eq(KafkaTopics.SUBMITTED), eq(REQUEST_ID.toString()), eq(payload));
    }

    private ExpenseEvent expenseEvent(String eventId, EventType eventType, UUID allocationId,
                                      String amount, UUID submissionId) {
        return new ExpenseEvent(UUID.fromString(eventId), REQUEST_ID, PROJECT_ID, allocationId, eventType,
            new BigDecimal(amount), "USD", OCCURRED_AT, EMPLOYEE_ID.toString(), EMPLOYEE_ID.toString(),
            "Travel", "Customer visit", new BigDecimal("125.50"), REQUEST_ID, 1, submissionId);
    }

    private void assertMatches(String fileName, ExpenseEvent event) throws Exception {
        assertThat(mapper.readTree(mapper.writeValueAsString(event))).isEqualTo(mapper.readTree(fixture(fileName)));
    }

    private static String fixture(String fileName) throws Exception {
        return Files.readString(Path.of("..", "integration-contracts", "v1", fileName));
    }
}
