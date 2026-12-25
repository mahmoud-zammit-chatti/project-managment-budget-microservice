package mahmoudrihem.budget.decisionservice.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "inbox_events")
public class InboxEvent {
    @Id
    @Column(name = "event_id")
    private UUID eventId;
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
}