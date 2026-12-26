ALTER TABLE allocations ADD COLUMN employee_id uuid;

ALTER TABLE reviews ADD COLUMN project_id uuid;
ALTER TABLE reviews ADD COLUMN employee_id uuid;
ALTER TABLE reviews ADD COLUMN original_request_id uuid;

UPDATE reviews r SET project_id = b.project_id
FROM categories c JOIN budgets b ON b.id = c.budget_id
WHERE r.category_id = c.id;

UPDATE reviews r SET original_request_id = COALESCE(a.original_request_id, r.request_id)
FROM allocations a WHERE r.allocation_id = a.id;
UPDATE reviews SET original_request_id = request_id WHERE type = 'INITIAL_SUBMISSION';

ALTER TABLE reviews ALTER COLUMN category_id DROP NOT NULL;
ALTER TABLE reviews DROP CONSTRAINT review_target_valid;
ALTER TABLE reviews ADD CONSTRAINT review_target_valid CHECK (
    (type = 'INITIAL_SUBMISSION' AND allocation_id IS NULL)
    OR (type <> 'INITIAL_SUBMISSION' AND allocation_id IS NOT NULL AND category_id IS NOT NULL)
);