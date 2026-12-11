-- rollback_V35.sql — manual rollback of V35__Scheduler_Alert_Tracking.sql
-- Roll back the application code first: Event and StorageLocation map these columns.
-- After running, delete the V35 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '35';

ALTER TABLE storage_locations DROP COLUMN last_capacity_alert_at;
ALTER TABLE storage_locations DROP COLUMN last_capacity_alert_level;
ALTER TABLE events DROP COLUMN reminder_1h_sent_at;
ALTER TABLE events DROP COLUMN reminder_24h_sent_at;
