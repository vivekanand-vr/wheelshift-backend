-- rollback_V31.sql — manual rollback of V31__Add_Notification_Read_At.sql
-- Roll back the application code first: the NotificationJob entity maps read_at.
-- Read state recorded after V31 is lost (old code uses sent_at for it).
-- After running, delete the V31 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '31';

DROP INDEX idx_notification_jobs_unread ON notification_jobs;
ALTER TABLE notification_jobs DROP COLUMN read_at;
