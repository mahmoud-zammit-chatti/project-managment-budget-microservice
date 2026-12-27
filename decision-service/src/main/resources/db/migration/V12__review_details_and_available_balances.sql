ALTER TABLE reviews ADD COLUMN title VARCHAR(200);
ALTER TABLE reviews ADD COLUMN reason TEXT;

ALTER TABLE budgets DROP CONSTRAINT budgets_total_amount_check;
ALTER TABLE budgets ADD CONSTRAINT budgets_total_amount_nonnegative
    CHECK (total_amount >= 0 AND total_amount <> 'NaN'::numeric);
ALTER TABLE categories DROP CONSTRAINT category_limit_valid;
ALTER TABLE categories ADD CONSTRAINT category_limit_valid
    CHECK (limit_amount >= 0 AND limit_amount <> 'NaN'::numeric);

UPDATE categories c
SET limit_amount = c.limit_amount - a.committed_amount
FROM (
    SELECT category_id, SUM(CASE WHEN completed_at IS NOT NULL
        THEN COALESCE(final_spent_amount, approved_amount) ELSE approved_amount END) AS committed_amount
    FROM allocations
    GROUP BY category_id
) a
WHERE c.id = a.category_id;

UPDATE budgets b
SET total_amount = b.total_amount - a.committed_amount
FROM (
    SELECT c.budget_id, SUM(CASE WHEN a.completed_at IS NOT NULL
        THEN COALESCE(a.final_spent_amount, a.approved_amount) ELSE a.approved_amount END) AS committed_amount
    FROM allocations a
    JOIN categories c ON c.id = a.category_id
    GROUP BY c.budget_id
) a
WHERE b.id = a.budget_id;
