package mahmoudrihembaha.budget.expenseservice.kafka;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "processed_events")
public class ProcessedEvent {
    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "request_id", nullable = false)
    private UUID requestId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    protected ProcessedEvent() {}

    public ProcessedEvent(UUID eventId, UUID requestId) {
        this.eventId = eventId;
        this.requestId = requestId;
        this.processedAt = Instant.now();
    }
}
