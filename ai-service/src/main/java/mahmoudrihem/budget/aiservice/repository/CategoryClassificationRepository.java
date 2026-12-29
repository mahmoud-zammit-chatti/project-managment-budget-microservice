package mahmoudrihem.budget.aiservice.repository;

import mahmoudrihem.budget.aiservice.entity.CategoryClassificationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CategoryClassificationRepository extends JpaRepository<CategoryClassificationEntity, Long> {
    Optional<CategoryClassificationEntity> findByIdempotencyKey(String idempotencyKey);
}