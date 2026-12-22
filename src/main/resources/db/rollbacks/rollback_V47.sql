-- rollback_V47.sql — manual rollback of V47__Add_Push_Devices.sql
-- Roll back the application code first: PushDevice maps this table, and older code cannot read PUSH rows, so the
-- PUSH jobs and preferences are deleted.
-- After running, delete the V47 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '47';

DELETE FROM notification_jobs WHERE channel = 'PUSH';
DELETE FROM notification_preferences WHERE channel = 'PUSH';

DROP TABLE push_devices;
