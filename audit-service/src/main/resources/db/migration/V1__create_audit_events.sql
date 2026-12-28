CREATE TABLE audit_events (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(100) NOT NULL,
    event_version INTEGER NOT NULL,
    entity_type VARCHAR(100) NOT NULL,
    entity_id VARCHAR(255) NOT NULL,
    action VARCHAR(150) NOT NULL,
    project_id UUID,
    actor_id UUID,
    actor_role VARCHAR(80),
    occurred_at TIMESTAMPTZ NOT NULL,
    correlation_id UUID,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_entity ON audit_events (entity_type, entity_id, occurred_at DESC);
CREATE INDEX idx_audit_project ON audit_events (project_id, occurred_at DESC);
CREATE INDEX idx_audit_correlation ON audit_events (correlation_id, occurred_at DESC);
CREATE INDEX idx_audit_occurred ON audit_events (occurred_at DESC, event_id);
