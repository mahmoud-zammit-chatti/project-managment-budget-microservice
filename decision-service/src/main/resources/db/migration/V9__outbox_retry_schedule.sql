ALTER TABLE outbox_events ADD COLUMN next_attempt_at timestamptz;
