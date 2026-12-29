package mahmoudrihem.budget.auditservice.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import mahmoudrihem.budget.auditservice.dto.AuditEvent;
import mahmoudrihem.budget.auditservice.dto.StoredAuditEvent;
import mahmoudrihem.budget.auditservice.entity.AuditEventEntity;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AuditRepository {
    private final EntityManager entityManager;
    private final ObjectMapper mapper;
    private static final TypeReference<Map<String, String>> DETAILS = new TypeReference<>() {};

    public AuditRepository(EntityManager entityManager, ObjectMapper mapper) {
        this.entityManager = entityManager;
        this.mapper = mapper;
    }

    public boolean insertIfAbsent(AuditEvent event) {
        String details = mapper.writeValueAsString(event.details() == null ? Map.of() : event.details());
        return entityManager.createNativeQuery("""
                INSERT INTO audit_events
                (event_id, event_type, event_version, entity_type, entity_id, action, project_id,
                 actor_id, actor_role, occurred_at, correlation_id, details)
                VALUES (:eventId, :eventType, :eventVersion, :entityType, :entityId, :action, :projectId,
                        :actorId, :actorRole, :occurredAt, :correlationId, CAST(:details AS jsonb))
                ON CONFLICT (event_id) DO NOTHING
                """)
                .setParameter("eventId", event.eventId())
                .setParameter("eventType", event.eventType())
                .setParameter("eventVersion", event.eventVersion())
                .setParameter("entityType", event.entityType())
                .setParameter("entityId", event.entityId())
                .setParameter("action", event.action())
                .setParameter("projectId", event.projectId())
                .setParameter("actorId", event.actorId())
                .setParameter("actorRole", event.actorRole())
                .setParameter("occurredAt", event.occurredAt())
                .setParameter("correlationId", event.correlationId())
                .setParameter("details", details)
                .executeUpdate() == 1;
    }

    private StoredAuditEvent toStored(AuditEventEntity entity) {
        AuditEvent event = new AuditEvent(
                entity.getEventId(), entity.getEventType(), entity.getEventVersion(), entity.getEntityType(),
                entity.getEntityId(), entity.getAction(), entity.getProjectId(), entity.getActorId(),
                entity.getActorRole(), entity.getOccurredAt(), entity.getCorrelationId(),
                mapper.convertValue(entity.getDetails(), DETAILS));
        return new StoredAuditEvent(event, entity.getReceivedAt());
    }

    public Optional<StoredAuditEvent> find(UUID id) {
        return Optional.ofNullable(entityManager.find(AuditEventEntity.class, id)).map(this::toStored);
    }

    public List<StoredAuditEvent> search(UUID projectId, UUID correlationId, String entityType,
                                          String entityId, int limit, int offset) {
        StringBuilder jpql = new StringBuilder("SELECT e FROM AuditEventEntity e WHERE 1 = 1");
        Map<String, Object> parameters = new HashMap<>();
        if (projectId != null) {
            jpql.append(" AND e.projectId = :projectId");
            parameters.put("projectId", projectId);
        }
        if (correlationId != null) {
            jpql.append(" AND e.correlationId = :correlationId");
            parameters.put("correlationId", correlationId);
        }
        if (entityType != null) {
            jpql.append(" AND e.entityType = :entityType");
            parameters.put("entityType", entityType);
        }
        if (entityId != null) {
            jpql.append(" AND e.entityId = :entityId");
            parameters.put("entityId", entityId);
        }
        jpql.append(" ORDER BY e.occurredAt DESC, e.eventId");
        TypedQuery<AuditEventEntity> query = entityManager.createQuery(jpql.toString(), AuditEventEntity.class);
        parameters.forEach(query::setParameter);
        return query.setFirstResult(offset).setMaxResults(limit).getResultList().stream().map(this::toStored).toList();
    }
}
