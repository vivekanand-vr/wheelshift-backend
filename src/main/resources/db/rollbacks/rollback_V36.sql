-- rollback_V36.sql — manual rollback of V36__Add_Notification_Preference_Time_Zone.sql
-- Roll back the application code first: NotificationPreference maps time_zone.
-- After running, delete the V36 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '36';

ALTER TABLE notification_preferences DROP COLUMN time_zone;
