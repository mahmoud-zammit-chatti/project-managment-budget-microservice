package mahmoudrihem.budget.decisionservice;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.allocation-consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false"
})
class OutboxRepositoryTests {
    private static final String AUDIT_TYPE = "test.audit.outbox-retry.v1";
    private static final String EXPENSE_TYPE = "test.expense.outbox-retry.v1";

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    @Transactional
    void dueOutboxQuerySelectsOnlyAggregateHeadAndDoesNotHoldUpOtherAggregates() {
        Instant now = Instant.now();
        UUID aggregateId = UUID.randomUUID();
        OutboxEvent deferredHead = pendingEvent(aggregateId, AUDIT_TYPE, now.plusSeconds(60));
        OutboxEvent laterForSameAggregate = pendingEvent(aggregateId, EXPENSE_TYPE, null);
        OutboxEvent independentAggregate = pendingEvent(UUID.randomUUID(), AUDIT_TYPE, null);
        outboxEventRepository.saveAndFlush(deferredHead);
        outboxEventRepository.saveAndFlush(laterForSameAggregate);
        outboxEventRepository.saveAndFlush(independentAggregate);
        entityManager.clear();

        List<OutboxEvent> dueEvents = outboxEventRepository.lockUnpublishedByEventTypes(
                List.of(AUDIT_TYPE, EXPENSE_TYPE), now, PageRequest.of(0, 10));

        assertEquals(List.of(independentAggregate.getId()), dueEvents.stream().map(OutboxEvent::getId).toList());
    }

    private static OutboxEvent pendingEvent(UUID aggregateId, String eventType, Instant nextAttemptAt) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload("{}");
        event.setCreatedAt(Instant.now());
        event.setNextAttemptAt(nextAttemptAt);
        return event;
    }
}
