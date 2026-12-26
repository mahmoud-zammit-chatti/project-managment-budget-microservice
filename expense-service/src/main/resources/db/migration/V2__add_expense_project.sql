-- Existing expenses retain NULL until their actual project is known.
ALTER TABLE expenses ADD COLUMN project_id UUID;
-- Enforce project IDs on new or updated rows without inventing IDs for old rows.
ALTER TABLE expenses ADD CONSTRAINT expenses_project_required CHECK (project_id IS NOT NULL) NOT VALID;
CREATE INDEX idx_expenses_project_id ON expenses (project_id);
