package mahmoudrihembaha.budget.expenseservice.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @Column(name = "event_id", updatable = false)
    private UUID eventId;

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "outbox_sequence", nullable = false, insertable = false, updatable = false)
    @ColumnDefault("nextval('outbox_events_outbox_sequence_seq')")
    private Long outboxSequence;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 40, updatable = false)
    private EventType eventType;

    @Column(nullable = false, columnDefinition = "text", updatable = false)
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "kafka_status", nullable = false, length = 16)
    private DeliveryStatus kafkaStatus = DeliveryStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "audit_status", nullable = false, length = 16)
    private DeliveryStatus auditStatus = DeliveryStatus.PENDING;

    @Column(name = "kafka_attempts", nullable = false)
    private int kafkaAttempts;

    @Column(name = "audit_attempts", nullable = false)
    private int auditAttempts;

    @Column(name = "next_kafka_attempt_at")
    private Instant nextKafkaAttemptAt;

    @Column(name = "next_audit_attempt_at")
    private Instant nextAuditAttemptAt;

    @Column(name = "kafka_last_error", length = 1000)
    private String kafkaLastError;

    @Column(name = "audit_last_error", length = 1000)
    private String auditLastError;

    @Version
    @Column(nullable = false)
    private Long version;

    protected OutboxEvent() {}

    public OutboxEvent(ExpenseEvent event, String payload) {
        this.eventId = event.eventId();
        this.requestId = event.requestId();
        this.eventType = event.eventType();
        this.payload = payload;
        this.createdAt = event.timestamp();
        this.nextKafkaAttemptAt = createdAt;
        this.nextAuditAttemptAt = createdAt;
    }

    public boolean isDue(Destination destination, Instant now) {
        DeliveryStatus status = destination == Destination.KAFKA ? kafkaStatus : auditStatus;
        Instant next = destination == Destination.KAFKA ? nextKafkaAttemptAt : nextAuditAttemptAt;
        return status == DeliveryStatus.PENDING && (next == null || !now.isBefore(next));
    }

    public void acknowledge(Destination destination) {
        if (destination == Destination.KAFKA) {
            kafkaStatus = DeliveryStatus.DELIVERED;
            nextKafkaAttemptAt = null;
            kafkaLastError = null;
        } else {
            auditStatus = DeliveryStatus.DELIVERED;
            nextAuditAttemptAt = null;
            auditLastError = null;
        }
    }

    public void recordFailure(Destination destination, Instant now, int maxAttempts, String error) {
        int attempts = (destination == Destination.KAFKA ? kafkaAttempts : auditAttempts) + 1;
        DeliveryStatus status = attempts >= maxAttempts ? DeliveryStatus.FAILED : DeliveryStatus.PENDING;
        long delay = Math.min(300L, 1L << Math.min(attempts, 9));
        Instant next = status == DeliveryStatus.FAILED ? null : now.plusSeconds(delay);
        String message = error == null ? "Delivery failed" : error.substring(0, Math.min(error.length(), 1000));
        if (destination == Destination.KAFKA) {
            kafkaAttempts = attempts;
            kafkaStatus = status;
            nextKafkaAttemptAt = next;
            kafkaLastError = message;
        } else {
            auditAttempts = attempts;
            auditStatus = status;
            nextAuditAttemptAt = next;
            auditLastError = message;
        }
    }

    public void defer(Destination destination, Instant nextAttempt, String reason) {
        if (destination == Destination.KAFKA && kafkaStatus == DeliveryStatus.PENDING) {
            nextKafkaAttemptAt = nextAttempt;
            kafkaLastError = reason;
        } else if (destination == Destination.AUDIT && auditStatus == DeliveryStatus.PENDING) {
            nextAuditAttemptAt = nextAttempt;
            auditLastError = reason;
        }
    }
    // Call from an internal operator workflow after resolving the failure.
    public void resetFailed(Destination destination, Instant now) {
        if (destination == Destination.KAFKA && kafkaStatus == DeliveryStatus.FAILED) {
            kafkaStatus = DeliveryStatus.PENDING;
            kafkaAttempts = 0;
            nextKafkaAttemptAt = now;
            kafkaLastError = null;
        } else if (destination == Destination.AUDIT && auditStatus == DeliveryStatus.FAILED) {
            auditStatus = DeliveryStatus.PENDING;
            auditAttempts = 0;
            nextAuditAttemptAt = now;
            auditLastError = null;
        }
    }

    public boolean isFullyDelivered() {
        return kafkaStatus == DeliveryStatus.DELIVERED && auditStatus == DeliveryStatus.DELIVERED;
    }

    public UUID getEventId() { return eventId; }
    public UUID getRequestId() { return requestId; }
    public EventType getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public DeliveryStatus getKafkaStatus() { return kafkaStatus; }
    public DeliveryStatus getAuditStatus() { return auditStatus; }
    public int getKafkaAttempts() { return kafkaAttempts; }
    public int getAuditAttempts() { return auditAttempts; }
}