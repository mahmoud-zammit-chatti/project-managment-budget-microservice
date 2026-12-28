package mahmoudrihem.budget.auditservice.service;

import mahmoudrihem.budget.auditservice.dto.AuditEvent;
import mahmoudrihem.budget.auditservice.dto.StoredAuditEvent;
import mahmoudrihem.budget.auditservice.repository.AuditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuditService {
    private final AuditRepository repository;

    public AuditService(AuditRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public boolean record(AuditEvent event) {
        if (event == null || event.eventId() == null
                || !"audit.entity-action.v1".equals(event.eventType()) || event.eventVersion() != 1
                || blank(event.entityType()) || event.entityId() == null || blank(event.action())
                || event.occurredAt() == null) {
            throw new IllegalArgumentException("Invalid audit.entity-action.v1 event");
        }
        return repository.insertIfAbsent(event);
    }

    @Transactional(readOnly = true)
    public Optional<StoredAuditEvent> find(UUID id) {
        return repository.find(id);
    }

    @Transactional(readOnly = true)
    public List<StoredAuditEvent> search(UUID projectId, UUID correlationId, String entityType,
                                         String entityId, int limit, int offset) {
        return repository.search(projectId, correlationId, entityType, entityId, limit, offset);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
