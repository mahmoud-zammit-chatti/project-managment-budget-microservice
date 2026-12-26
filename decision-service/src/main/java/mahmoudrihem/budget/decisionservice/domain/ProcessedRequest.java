package mahmoudrihem.budget.decisionservice.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "processed_requests")
public class ProcessedRequest {
    @Id
    @Column(name = "request_id")
    private UUID requestId;
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}