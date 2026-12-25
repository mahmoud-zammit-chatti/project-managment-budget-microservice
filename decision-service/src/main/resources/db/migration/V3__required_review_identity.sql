ALTER TABLE allocations ALTER COLUMN employee_id SET NOT NULL;

ALTER TABLE reviews ADD COLUMN budget_id uuid REFERENCES budgets(id);
UPDATE reviews r SET budget_id = b.id FROM budgets b WHERE b.project_id = r.project_id;
ALTER TABLE reviews ALTER COLUMN budget_id SET NOT NULL;
ALTER TABLE reviews ALTER COLUMN project_id SET NOT NULL;
ALTER TABLE reviews ALTER COLUMN employee_id SET NOT NULL;
ALTER TABLE reviews ALTER COLUMN original_request_id SET NOT NULL;