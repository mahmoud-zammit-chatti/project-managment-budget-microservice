package mahmoudrihem.budget.auditservice.repository;

import mahmoudrihem.budget.auditservice.dto.AuditEvent;
import mahmoudrihem.budget.auditservice.dto.StoredAuditEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private static final TypeReference<Map<String, String>> DETAILS = new TypeReference<>() {};

    public AuditRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public boolean insertIfAbsent(AuditEvent event) {
        String details = mapper.writeValueAsString(event.details() == null ? Map.of() : event.details());
        return jdbc.update("""
                INSERT INTO audit_events
                (event_id, event_type, event_version, entity_type, entity_id, action, project_id,
                 actor_id, actor_role, occurred_at, correlation_id, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                ON CONFLICT (event_id) DO NOTHING
                """, event.eventId(), event.eventType(), event.eventVersion(), event.entityType(),
                event.entityId(), event.action(), event.projectId(), event.actorId(), event.actorRole(),
                Timestamp.from(event.occurredAt()), event.correlationId(), details) == 1;
    }

    private final RowMapper<StoredAuditEvent> rowMapper = this::mapRow;

    private StoredAuditEvent mapRow(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        AuditEvent event = new AuditEvent(
                rs.getObject("event_id", UUID.class), rs.getString("event_type"), rs.getInt("event_version"),
                rs.getString("entity_type"), rs.getString("entity_id"), rs.getString("action"),
                rs.getObject("project_id", UUID.class), rs.getObject("actor_id", UUID.class),
                rs.getString("actor_role"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getObject("correlation_id", UUID.class), mapper.readValue(rs.getString("details"), DETAILS));
        return new StoredAuditEvent(event, rs.getTimestamp("received_at").toInstant());
    }

    public Optional<StoredAuditEvent> find(UUID id) {
        return jdbc.query("SELECT * FROM audit_events WHERE event_id = ?", rowMapper, id)
                .stream().findFirst();
    }

    public List<StoredAuditEvent> search(UUID projectId, UUID correlationId, String entityType,
                                          String entityId, int limit, int offset) {
        StringBuilder sql = new StringBuilder("SELECT * FROM audit_events WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND project_id = ?"); args.add(projectId); }
        if (correlationId != null) { sql.append(" AND correlation_id = ?"); args.add(correlationId); }
        if (entityType != null) { sql.append(" AND entity_type = ?"); args.add(entityType); }
        if (entityId != null) { sql.append(" AND entity_id = ?"); args.add(entityId); }
        sql.append(" ORDER BY occurred_at DESC, event_id LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), rowMapper, args.toArray());
    }
}
