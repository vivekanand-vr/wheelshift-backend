-- rollback_V39.sql — manual rollback of V39__Workflow_Notifications.sql
-- Roll back the application code first: Reservation maps expiry_reminder_sent_at.
-- After running, delete the V39 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '39';

DELETE FROM notification_templates
WHERE name IN ('reservation_cancelled', 'reservation_expired', 'inspection_failed') AND channel = 'IN_APP' AND version = 1;
ALTER TABLE reservations DROP COLUMN expiry_reminder_sent_at;
