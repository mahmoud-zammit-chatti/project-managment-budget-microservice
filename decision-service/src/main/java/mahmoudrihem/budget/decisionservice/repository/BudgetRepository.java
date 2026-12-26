package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BudgetRepository extends JpaRepository<Budget, UUID> {
    Optional<Budget> findByProjectId(UUID projectId);
    List<Budget> findByProjectIdIn(Collection<UUID> projectIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Budget b where b.id = :id")
    Optional<Budget> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Budget b where b.projectId = :projectId")
    Optional<Budget> lockByProjectId(@Param("projectId") UUID projectId);
}