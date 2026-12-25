ALTER TABLE outbox_events
    ADD COLUMN outbox_sequence bigint GENERATED ALWAYS AS IDENTITY;

CREATE UNIQUE INDEX outbox_events_sequence_uq ON outbox_events (outbox_sequence);
