package mahmoudrihembaha.budget.expenseservice.kafka;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeferredDecisionEventRepository extends JpaRepository<DeferredDecisionEvent, Long> {
    Optional<DeferredDecisionEvent> findByEventId(UUID eventId);

    void deleteByEventId(UUID eventId);

    @Query("""
        select event.eventId from DeferredDecisionEvent event
        where event.nextAttemptAt <= :now
          and not exists (
            select prior.eventId from DeferredDecisionEvent prior
            where prior.requestId = event.requestId and prior.deferredSequence < event.deferredSequence
          )
        order by event.deferredSequence
        """)
    List<UUID> findDueEventIds(@Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select event from DeferredDecisionEvent event where event.eventId = :eventId")
    Optional<DeferredDecisionEvent> lockByEventId(@Param("eventId") UUID eventId);
}