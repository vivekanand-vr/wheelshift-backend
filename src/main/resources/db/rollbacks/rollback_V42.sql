-- rollback_V42.sql — manual rollback of V42__Notification_Delivery_Retries.sql
-- Roll back the application code first: NotificationJob maps last_attempt_at.
-- After running, delete the V42 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '42';

DROP INDEX idx_notification_jobs_stuck ON notification_jobs;
DROP INDEX idx_notification_jobs_retry ON notification_jobs;
ALTER TABLE notification_jobs DROP COLUMN last_attempt_at;
