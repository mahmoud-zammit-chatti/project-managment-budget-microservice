package mahmoudrihembaha.budget.expenseservice.outbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    @Query("""
        select e.eventId from OutboxEvent e
        where (:kafkaEnabled = true and e.kafkaStatus = :pending and (e.nextKafkaAttemptAt is null or e.nextKafkaAttemptAt <= :now))
           or (:auditEnabled = true and e.auditStatus = :pending and (e.nextAuditAttemptAt is null or e.nextAuditAttemptAt <= :now))
        order by e.outboxSequence
        """)
    List<UUID> findDueIds(@Param("pending") DeliveryStatus pending, @Param("now") Instant now,
                          @Param("kafkaEnabled") boolean kafkaEnabled, @Param("auditEnabled") boolean auditEnabled,
                          Pageable pageable);

    @Query("""
        select e.eventId from OutboxEvent e
        where e.kafkaStatus = :pending and (e.nextKafkaAttemptAt is null or e.nextKafkaAttemptAt <= :now)
          and not exists (
            select prior.eventId from OutboxEvent prior
            where prior.requestId = e.requestId and prior.outboxSequence < e.outboxSequence
              and prior.kafkaStatus <> :delivered
          )
        order by e.outboxSequence
        """)
    List<UUID> findDueKafkaIds(@Param("pending") DeliveryStatus pending,
                               @Param("delivered") DeliveryStatus delivered,
                               @Param("now") Instant now, Pageable pageable);

    @Query("""
        select e.eventId from OutboxEvent e
        where e.auditStatus = :pending and (e.nextAuditAttemptAt is null or e.nextAuditAttemptAt <= :now)
          and not exists (
            select prior.eventId from OutboxEvent prior
            where prior.requestId = e.requestId and prior.outboxSequence < e.outboxSequence
              and prior.auditStatus <> :delivered
          )
        order by e.outboxSequence
        """)
    List<UUID> findDueAuditIds(@Param("pending") DeliveryStatus pending,
                               @Param("delivered") DeliveryStatus delivered,
                               @Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from OutboxEvent e where e.eventId = :id")
    Optional<OutboxEvent> lockById(@Param("id") UUID id);

    List<OutboxEvent> findByRequestId(UUID requestId);
}