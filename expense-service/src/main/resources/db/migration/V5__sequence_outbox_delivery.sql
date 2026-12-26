ALTER TABLE outbox_events ADD COLUMN outbox_sequence BIGINT;

WITH ordered_events AS (
    SELECT event_id, ROW_NUMBER() OVER (ORDER BY created_at, event_id) AS sequence
    FROM outbox_events
)
UPDATE outbox_events event
SET outbox_sequence = ordered_events.sequence
FROM ordered_events
WHERE event.event_id = ordered_events.event_id;

CREATE SEQUENCE outbox_events_outbox_sequence_seq;
SELECT setval('outbox_events_outbox_sequence_seq', COALESCE(MAX(outbox_sequence), 0) + 1, false)
FROM outbox_events;
ALTER SEQUENCE outbox_events_outbox_sequence_seq OWNED BY outbox_events.outbox_sequence;
ALTER TABLE outbox_events ALTER COLUMN outbox_sequence
    SET DEFAULT nextval('outbox_events_outbox_sequence_seq');
ALTER TABLE outbox_events ALTER COLUMN outbox_sequence SET NOT NULL;

CREATE UNIQUE INDEX idx_outbox_sequence ON outbox_events (outbox_sequence);
CREATE INDEX idx_outbox_request_sequence ON outbox_events (request_id, outbox_sequence);
