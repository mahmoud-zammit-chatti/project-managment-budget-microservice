ALTER TABLE allocations ADD COLUMN expiry_notified_at timestamptz;

UPDATE allocations
SET expiry_notified_at = updated_at
WHERE status IN ('EXPIRED', 'AWAITING_FINAL_AMOUNT');
