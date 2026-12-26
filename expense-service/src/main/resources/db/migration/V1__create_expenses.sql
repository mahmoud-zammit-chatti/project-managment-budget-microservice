CREATE TABLE expenses (
    request_id UUID PRIMARY KEY,
    employee_id VARCHAR(100) NOT NULL,
    title VARCHAR(200) NOT NULL,
    reason VARCHAR(2000) NOT NULL,
    requested_amount NUMERIC(19, 3) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    allocation_id UUID,
    allocated_amount NUMERIC(19, 3),
    spent_amount NUMERIC(19, 3),
    final_amount NUMERIC(19, 3),
    allocation_deadline TIMESTAMPTZ,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT expenses_requested_amount_positive CHECK (requested_amount > 0),
    CONSTRAINT expenses_currency_format CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT expenses_spending_bounds CHECK (
        (allocated_amount IS NULL OR allocated_amount >= 0)
        AND (spent_amount IS NULL OR (spent_amount >= 0 AND
            (allocated_amount IS NULL OR spent_amount <= allocated_amount)))
        AND (final_amount IS NULL OR (final_amount >= 0 AND
            (allocated_amount IS NULL OR final_amount <= allocated_amount)))
    ),
    CONSTRAINT expenses_status_valid CHECK (status IN (
        'PENDING_DECISION', 'APPROVED', 'REJECTED', 'ALLOCATED',
        'IN_PROGRESS', 'FINALIZED', 'EXPIRED'
    ))
);

CREATE INDEX idx_expenses_employee_id ON expenses (employee_id);
CREATE INDEX idx_expenses_allocation_id ON expenses (allocation_id)
    WHERE allocation_id IS NOT NULL;
