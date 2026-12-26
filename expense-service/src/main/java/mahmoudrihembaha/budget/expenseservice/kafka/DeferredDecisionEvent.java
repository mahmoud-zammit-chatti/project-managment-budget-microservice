package mahmoudrihembaha.budget.expenseservice.kafka;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "deferred_decision_events")
public class DeferredDecisionEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "deferred_sequence")
    private Long deferredSequence;

    @Column(name = "event_id", nullable = false, unique = true, updatable = false)
    private UUID eventId;

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(nullable = false, length = 200, updatable = false)
    private String topic;

    @Column(nullable = false, columnDefinition = "text", updatable = false)
    private String payload;

    @Column(name = "first_seen_at", nullable = false, updatable = false)
    private Instant firstSeenAt;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    protected DeferredDecisionEvent() {}

    public DeferredDecisionEvent(UUID eventId, UUID requestId, String topic, String payload,
                                 Instant firstSeenAt, String reason) {
        this.eventId = eventId;
        this.requestId = requestId;
        this.topic = topic;
        this.payload = payload;
        this.firstSeenAt = firstSeenAt;
        this.nextAttemptAt = firstSeenAt;
        this.lastError = truncate(reason);
    }

    public boolean isDue(Instant now) {
        return !now.isBefore(nextAttemptAt);
    }

    public void recordRetry(Instant now, String reason) {
        retryCount++;
        long delaySeconds = Math.min(300L, 1L << Math.min(retryCount, 9));
        nextAttemptAt = now.plusSeconds(delaySeconds);
        lastError = truncate(reason);
    }

    private static String truncate(String value) {
        if (value == null) {
            return "Prerequisite event is unavailable";
        }
        return value.substring(0, Math.min(value.length(), 1000));
    }

    public Long getDeferredSequence() { return deferredSequence; }
    public UUID getEventId() { return eventId; }
    public UUID getRequestId() { return requestId; }
    public String getTopic() { return topic; }
    public String getPayload() { return payload; }
    public Instant getFirstSeenAt() { return firstSeenAt; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public int getRetryCount() { return retryCount; }
    public String getLastError() { return lastError; }
}