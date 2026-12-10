-- rollback_V23.sql — manual rollback of V23__Add_Notification_Digest_Support.sql
-- Restores the single-column scheduled_for index. Safe: indexes and a column comment only.
-- After running, delete the V23 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '23';

DROP INDEX idx_notification_jobs_digest ON notification_jobs;
CREATE INDEX idx_scheduled ON notification_jobs (scheduled_for);
ALTER TABLE notification_jobs
    MODIFY COLUMN scheduled_for DATETIME NULL COMMENT 'For delayed/digest notifications';
