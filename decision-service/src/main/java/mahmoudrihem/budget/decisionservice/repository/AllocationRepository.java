package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.domain.Allocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AllocationRepository extends JpaRepository<Allocation, UUID> {
    Optional<Allocation> findByOriginalRequestId(UUID requestId);
    List<Allocation> findByCategoryId(UUID categoryId);
    boolean existsByCategory_IdAndCompletedAtIsNull(UUID categoryId);

    @Query("select sum(case when a.completedAt is not null then coalesce(a.finalSpentAmount, a.approvedAmount) else a.approvedAmount end) from Allocation a where a.category.id = :categoryId")
    BigDecimal sumCommittedAmountByCategoryId(@Param("categoryId") UUID categoryId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Allocation a where a.id = :id")
    Optional<Allocation> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Allocation a where a.originalRequestId = :requestId")
    Optional<Allocation> lockByOriginalRequestId(@Param("requestId") UUID requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Allocation a where a.status = mahmoudrihem.budget.decisionservice.domain.AllocationStatus.ACTIVE and a.deadline <= :now order by a.deadline, a.id")
    List<Allocation> lockDueActiveAllocations(@Param("now") java.time.Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Allocation a where a.completedAt is null and a.expiryNotifiedAt is null and a.deadline <= :now and a.status in (mahmoudrihem.budget.decisionservice.domain.AllocationStatus.ACTIVE, mahmoudrihem.budget.decisionservice.domain.AllocationStatus.EXPIRED, mahmoudrihem.budget.decisionservice.domain.AllocationStatus.AWAITING_FINAL_AMOUNT, mahmoudrihem.budget.decisionservice.domain.AllocationStatus.AWAITING_MANAGER_REVIEW) order by a.deadline, a.id")
    List<Allocation> lockDueAllocationsForExpiryNotification(@Param("now") java.time.Instant now, Pageable pageable);
}