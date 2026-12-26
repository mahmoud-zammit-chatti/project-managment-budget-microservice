package mahmoudrihem.budget.decisionservice.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditKafkaEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        String entityType,
        String entityId,
        String action,
        UUID projectId,
        UUID actorId,
        String actorRole,
        Instant occurredAt,
        UUID correlationId,
        Map<String, String> details
) {
}