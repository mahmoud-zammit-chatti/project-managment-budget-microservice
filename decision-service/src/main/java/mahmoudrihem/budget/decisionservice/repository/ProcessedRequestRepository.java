package mahmoudrihem.budget.decisionservice.repository;

import mahmoudrihem.budget.decisionservice.domain.ProcessedRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface ProcessedRequestRepository extends JpaRepository<ProcessedRequest, UUID> {
}