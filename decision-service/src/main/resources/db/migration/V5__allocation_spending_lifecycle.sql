ALTER TABLE allocations
    ADD COLUMN amount_spent numeric(19, 4) NOT NULL DEFAULT 0,
    ADD CONSTRAINT allocation_amount_spent_valid
        CHECK (amount_spent <> 'NaN'::numeric AND amount_spent >= 0 AND amount_spent <= approved_amount);

CREATE UNIQUE INDEX one_pending_final_spending_review_per_allocation
    ON reviews (allocation_id)
    WHERE allocation_id IS NOT NULL AND type = 'FINAL_SPENDING';
