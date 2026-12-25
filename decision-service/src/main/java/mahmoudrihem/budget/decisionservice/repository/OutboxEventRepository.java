package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from OutboxEvent e where e.publishedAt is null and e.eventType = 'audit.entity-action.v1' order by e.outboxSequence, e.id")
    List<OutboxEvent> lockUnpublished(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from OutboxEvent e where e.publishedAt is null and e.eventType in :eventTypes order by e.outboxSequence, e.id")
    List<OutboxEvent> lockUnpublishedByEventTypes(@Param("eventTypes") List<String> eventTypes, Pageable pageable);
}