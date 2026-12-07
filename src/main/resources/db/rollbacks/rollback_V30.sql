-- rollback_V30.sql — manual rollback of V30__Recount_Storage_Location_Vehicles.sql
-- V30 only corrected data; the previous (drifted) counts cannot and should not be restored. Rolling back
-- the application code is enough. To let Flyway run V30 again, delete its history row:
--   DELETE FROM flyway_schema_history WHERE version = '30';
SELECT 'V30 is a data correction; nothing to undo' AS note;
