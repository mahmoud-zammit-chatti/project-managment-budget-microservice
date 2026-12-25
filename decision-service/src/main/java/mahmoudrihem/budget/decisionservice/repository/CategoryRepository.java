package mahmoudrihem.budget.decisionservice.repository;

import jakarta.persistence.LockModeType;
import mahmoudrihem.budget.decisionservice.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {
    List<Category> findByBudgetId(UUID budgetId);
    List<Category> findByBudget_IdOrderByCreatedAtAsc(UUID budgetId);
    Optional<Category> findByBudget_IdAndName(UUID budgetId, String name);
    boolean existsByBudget_Id(UUID budgetId);

    @Query("select coalesce(sum(c.limitAmount), 0) from Category c where c.budget.id = :budgetId")
    BigDecimal sumLimitAmountByBudgetId(@Param("budgetId") UUID budgetId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> lockById(@Param("id") UUID id);
}