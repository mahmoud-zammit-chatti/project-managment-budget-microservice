package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.ai.AiClassificationStatus;
import mahmoudrihem.budget.decisionservice.domain.AiClassificationWork;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiClassificationWorkRepository extends JpaRepository<AiClassificationWork, UUID> {
    Optional<AiClassificationWork> findByRequestId(UUID requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select work from AiClassificationWork work where work.status = :status " +
            "and work.leaseExpiresAt <= :now order by work.leaseExpiresAt")
    List<AiClassificationWork> lockExpiredClaims(
            @Param("status") AiClassificationStatus status, @Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select work from AiClassificationWork work where work.status in :statuses " +
            "and work.nextAttemptAt <= :now order by work.createdAt, work.id")
    List<AiClassificationWork> lockDue(
            @Param("statuses") Collection<AiClassificationStatus> statuses,
            @Param("now") Instant now,
            Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select work from AiClassificationWork work where work.id = :id")
    Optional<AiClassificationWork> lockById(@Param("id") UUID id);
}
