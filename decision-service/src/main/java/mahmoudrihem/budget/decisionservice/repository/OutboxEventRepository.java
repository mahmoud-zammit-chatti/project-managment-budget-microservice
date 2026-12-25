package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from OutboxEvent e where e.publishedAt is null and e.eventType = 'audit.entity-action.v1' " +
            "and (e.nextAttemptAt is null or e.nextAttemptAt <= :now) " +
            "and not exists (select prior.id from OutboxEvent prior where prior.aggregateId = e.aggregateId " +
            "and prior.eventType = 'audit.entity-action.v1' and prior.publishedAt is null " +
            "and prior.outboxSequence < e.outboxSequence) order by e.outboxSequence, e.id")
    List<OutboxEvent> lockUnpublished(@Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from OutboxEvent e where e.publishedAt is null and e.eventType in :eventTypes " +
            "and (e.nextAttemptAt is null or e.nextAttemptAt <= :now) " +
            "and not exists (select prior.id from OutboxEvent prior where prior.aggregateId = e.aggregateId " +
            "and prior.eventType in :eventTypes and prior.publishedAt is null " +
            "and prior.outboxSequence < e.outboxSequence) order by e.outboxSequence, e.id")
    List<OutboxEvent> lockUnpublishedByEventTypes(
            @Param("eventTypes") List<String> eventTypes,
            @Param("now") Instant now,
            Pageable pageable
    );
}