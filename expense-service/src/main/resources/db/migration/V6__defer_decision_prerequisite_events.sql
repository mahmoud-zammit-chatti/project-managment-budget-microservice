CREATE TABLE deferred_decision_events (
    deferred_sequence BIGSERIAL PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    request_id UUID NOT NULL,
    topic VARCHAR(200) NOT NULL,
    payload TEXT NOT NULL,
    first_seen_at TIMESTAMPTZ NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    retry_count INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(1000)
);

CREATE INDEX idx_deferred_decision_events_request_sequence
    ON deferred_decision_events (request_id, deferred_sequence);
CREATE INDEX idx_deferred_decision_events_next_attempt
    ON deferred_decision_events (next_attempt_at, deferred_sequence);