CREATE TABLE budgets (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL UNIQUE,
    currency char(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    total_amount numeric(19, 4) NOT NULL CHECK (total_amount > 0 AND total_amount <> 'NaN'::numeric),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);
CREATE FUNCTION prevent_budget_currency_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.currency IS DISTINCT FROM OLD.currency THEN
        RAISE EXCEPTION 'budget currency cannot be changed';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER budget_currency_immutable BEFORE UPDATE OF currency ON budgets
    FOR EACH ROW EXECUTE FUNCTION prevent_budget_currency_change();

CREATE TABLE categories (
    id uuid PRIMARY KEY,
    budget_id uuid NOT NULL REFERENCES budgets(id),
    name varchar(255) NOT NULL CHECK (length(trim(name)) > 0),
    limit_amount numeric(19, 4) NOT NULL,
    archived boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT category_name_per_budget UNIQUE (budget_id, name),
    CONSTRAINT category_limit_valid CHECK (limit_amount <> 'NaN'::numeric AND (limit_amount > 0 OR (archived AND limit_amount = 0)))
);

CREATE TABLE allocations (
    id uuid PRIMARY KEY,
    category_id uuid NOT NULL REFERENCES categories(id),
    original_request_id uuid NOT NULL UNIQUE,
    approved_amount numeric(19, 4) NOT NULL CHECK (approved_amount > 0 AND approved_amount <> 'NaN'::numeric),
    final_spent_amount numeric(19, 4) CHECK (final_spent_amount <> 'NaN'::numeric AND final_spent_amount >= 0 AND final_spent_amount <= approved_amount),
    deadline timestamptz NOT NULL,
    completed_at timestamptz,
    status varchar(32) NOT NULL CHECK (status IN ('ACTIVE', 'EXPIRED', 'CLOSED', 'AWAITING_FINAL_AMOUNT', 'AWAITING_MANAGER_REVIEW')),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT allocation_id_category_unique UNIQUE (id, category_id)
);
CREATE INDEX allocations_category_idx ON allocations(category_id);

CREATE TABLE reviews (
    id uuid PRIMARY KEY,
    request_id uuid NOT NULL UNIQUE,
    category_id uuid NOT NULL REFERENCES categories(id),
    allocation_id uuid REFERENCES allocations(id),
    type varchar(32) NOT NULL CHECK (type IN ('INITIAL_SUBMISSION', 'ADDITIONAL_FUNDING', 'FINAL_SPENDING')),
    requested_amount numeric(19, 4) NOT NULL,
    deadline timestamptz,
    created_at timestamptz NOT NULL,
    CONSTRAINT review_target_valid CHECK ((type = 'INITIAL_SUBMISSION' AND allocation_id IS NULL) OR (type <> 'INITIAL_SUBMISSION' AND allocation_id IS NOT NULL)),
    CONSTRAINT review_amount_valid CHECK (requested_amount <> 'NaN'::numeric AND ((type = 'FINAL_SPENDING' AND requested_amount >= 0) OR (type <> 'FINAL_SPENDING' AND requested_amount > 0))),
    CONSTRAINT review_allocation_category_fk FOREIGN KEY (allocation_id, category_id) REFERENCES allocations(id, category_id)
);
CREATE UNIQUE INDEX one_pending_addition_per_allocation ON reviews(allocation_id) WHERE type = 'ADDITIONAL_FUNDING';
CREATE INDEX reviews_category_idx ON reviews(category_id);

CREATE TABLE processed_requests (
    request_id uuid PRIMARY KEY,
    processed_at timestamptz NOT NULL
);

CREATE TABLE inbox_events (
    event_id uuid PRIMARY KEY,
    received_at timestamptz NOT NULL
);

CREATE TABLE outbox_events (
    id uuid PRIMARY KEY,
    event_type varchar(255) NOT NULL,
    aggregate_id uuid NOT NULL,
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    last_attempt_at timestamptz,
    last_error text
);
CREATE INDEX outbox_unpublished_idx ON outbox_events(created_at) WHERE published_at IS NULL;