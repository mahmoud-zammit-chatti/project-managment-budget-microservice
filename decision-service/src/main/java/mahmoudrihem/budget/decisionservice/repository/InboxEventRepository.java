package mahmoudrihem.budget.decisionservice.repository;

import mahmoudrihem.budget.decisionservice.domain.InboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface InboxEventRepository extends JpaRepository<InboxEvent, UUID> {
}