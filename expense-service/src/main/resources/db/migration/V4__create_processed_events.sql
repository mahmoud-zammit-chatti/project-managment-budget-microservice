CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    request_id UUID NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL
);
CREATE INDEX idx_processed_events_request_id ON processed_events (request_id);
