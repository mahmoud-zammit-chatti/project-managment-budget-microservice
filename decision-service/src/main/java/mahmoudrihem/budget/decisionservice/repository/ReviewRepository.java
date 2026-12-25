package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.domain.Review;
import mahmoudrihem.budget.decisionservice.domain.ReviewType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<Review, UUID> {
    Optional<Review> findByRequestId(UUID requestId);
    List<Review> findByAllocationIdAndType(UUID allocationId, ReviewType type);
    List<Review> findByAllocation_IdAndType(UUID allocationId, ReviewType type);
    List<Review> findByProjectIdInAndTypeOrderByCreatedAtAsc(Collection<UUID> projectIds, ReviewType type);
    boolean existsByAllocation_IdAndType(UUID allocationId, ReviewType type);
    boolean existsByBudget_Id(UUID budgetId);
    boolean existsByCategory_Id(UUID categoryId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Review r where r.id = :id")
    Optional<Review> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Review r where r.requestId = :requestId")
    Optional<Review> lockByRequestId(@Param("requestId") UUID requestId);
}