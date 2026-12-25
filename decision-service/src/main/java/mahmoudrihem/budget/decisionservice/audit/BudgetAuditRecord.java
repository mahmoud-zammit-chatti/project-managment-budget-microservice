package mahmoudrihem.budget.decisionservice.audit;

import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record BudgetAuditRecord(
        UUID eventId,
        String entityType,
        String entityId,
        String action,
        UUID projectId,
        UUID actorId,
        BudgetRole actorRole,
        Instant occurredAt,
        UUID correlationId,
        Map<String, String> details
) {
    public BudgetAuditRecord {
        details = Map.copyOf(details);
    }
}