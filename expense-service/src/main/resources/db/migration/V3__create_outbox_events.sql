CREATE TABLE outbox_events (
    event_id UUID PRIMARY KEY,
    request_id UUID NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    kafka_status VARCHAR(16) NOT NULL,
    audit_status VARCHAR(16) NOT NULL,
    kafka_attempts INTEGER NOT NULL DEFAULT 0,
    audit_attempts INTEGER NOT NULL DEFAULT 0,
    next_kafka_attempt_at TIMESTAMPTZ,
    next_audit_attempt_at TIMESTAMPTZ,
    kafka_last_error VARCHAR(1000),
    audit_last_error VARCHAR(1000),
    version BIGINT NOT NULL,
    CONSTRAINT outbox_kafka_status_valid CHECK (kafka_status IN ('PENDING', 'DELIVERED', 'FAILED')),
    CONSTRAINT outbox_audit_status_valid CHECK (audit_status IN ('PENDING', 'DELIVERED', 'FAILED'))
);

CREATE INDEX idx_outbox_pending_kafka ON outbox_events (next_kafka_attempt_at)
    WHERE kafka_status = 'PENDING';
CREATE INDEX idx_outbox_pending_audit ON outbox_events (next_audit_attempt_at)
    WHERE audit_status = 'PENDING';
CREATE INDEX idx_outbox_request_id ON outbox_events (request_id);
