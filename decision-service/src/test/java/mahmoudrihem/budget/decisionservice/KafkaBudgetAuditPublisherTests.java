package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.audit.KafkaBudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class KafkaBudgetAuditPublisherTests {
    private OutboxEventRepository outboxEventRepository;
    private KafkaBudgetAuditPublisher publisher;

    @BeforeEach
    void setUp() {
        outboxEventRepository = mock(OutboxEventRepository.class);
        publisher = new KafkaBudgetAuditPublisher(outboxEventRepository);
    }

    @Test
    void storesVersionedAuditEventInOutboxUsingBudgetIdAsAggregateKey() throws Exception {
        UUID budgetId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        BudgetAuditRecord auditRecord = new BudgetAuditRecord(
                eventId, "BUDGET", budgetId.toString(), "BUDGET_UPDATED", projectId,
                actorId, BudgetRole.PROJECT_MANAGER, Instant.parse("2026-01-01T10:00:00Z"),
                UUID.randomUUID(), Map.of("newTotalAmount", "125.00")
        );

        publisher.publish(auditRecord);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        OutboxEvent outboxEvent = captor.getValue();
        assertEquals(eventId, outboxEvent.getId());
        assertEquals(budgetId, outboxEvent.getAggregateId());
        assertEquals("audit.entity-action.v1", outboxEvent.getEventType());

        JsonNode payload = new ObjectMapper().readTree(outboxEvent.getPayload());
        assertEquals(eventId.toString(), payload.get("eventId").asText());
        assertEquals(1, payload.get("eventVersion").asInt());
        assertEquals("BUDGET_UPDATED", payload.get("action").asText());
        assertEquals("125.00", payload.get("details").get("newTotalAmount").asText());
        assertNotNull(outboxEvent.getCreatedAt());
    }

    @Test
    void usesActorAsAggregateForCollectionAuditRecords() {
        UUID actorId = UUID.randomUUID();
        BudgetAuditRecord auditRecord = new BudgetAuditRecord(
                UUID.randomUUID(), "BUDGET", "", "BUDGET_LISTED", null,
                actorId, BudgetRole.PROJECT_MANAGER, Instant.now(), null, Map.of("budgetCount", "0")
        );

        publisher.publish(auditRecord);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        assertEquals(actorId, captor.getValue().getAggregateId());
    }
}