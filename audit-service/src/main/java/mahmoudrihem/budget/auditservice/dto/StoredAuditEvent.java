package mahmoudrihem.budget.auditservice.dto;

import java.time.Instant;

public record StoredAuditEvent(AuditEvent event, Instant receivedAt) {}
