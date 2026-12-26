CREATE TABLE ai_classification_work (
    id uuid PRIMARY KEY,
    request_id uuid NOT NULL UNIQUE,
    review_id uuid NOT NULL,
    project_id uuid NOT NULL,
    budget_id uuid NOT NULL,
    title varchar(200) NOT NULL,
    reason text NOT NULL,
    candidate_categories text NOT NULL,
    idempotency_key varchar(100) NOT NULL UNIQUE,
    status varchar(20) NOT NULL CHECK (status IN ('PENDING', 'RETRY', 'PROCESSING', 'COMPLETED', 'FAILED')),
    attempt_count integer NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at timestamptz NOT NULL,
    lease_expires_at timestamptz,
    created_at timestamptz NOT NULL,
    completed_at timestamptz,
    last_error text
);

CREATE INDEX ai_classification_work_due_idx ON ai_classification_work(status, next_attempt_at, created_at);
CREATE INDEX ai_classification_work_lease_idx ON ai_classification_work(status, lease_expires_at);
