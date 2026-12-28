package mahmoudrihem.budget.auditservice.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

// Shared audit.entity-action.v1 envelope from Expense and Decision.
public record AuditEvent(
        UUID eventId, String eventType, int eventVersion,
        String entityType, String entityId, String action,
        UUID projectId, UUID actorId, String actorRole, Instant occurredAt,
        UUID correlationId, Map<String, String> details
) {}
