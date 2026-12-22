-- rollback_V45.sql — manual rollback of V45__Add_Inquiry_Follow_Up_Date.sql
-- Roll back the application code first: Inquiry maps follow_up_date. Planned follow-up dates are lost.
-- After running, delete the V45 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '45';

-- The foreign key on assigned_employee_id needs an index of its own again before the combined one goes
CREATE INDEX idx_inquiry_assigned_employee ON inquiries (assigned_employee_id);
DROP INDEX idx_inquiry_employee_follow_up ON inquiries;
ALTER TABLE inquiries DROP COLUMN follow_up_date;
