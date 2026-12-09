-- rollback_V32.sql — manual rollback of V32__Add_Task_Creator_And_Templates.sql
-- Roll back the application code first: the Task entity maps created_by_id.
-- Task creators recorded after V32 are lost.
-- After running, delete the V32 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '32';

DELETE FROM notification_templates WHERE name IN ('task_in_review', 'task_completed') AND channel = 'IN_APP' AND version = 1;
ALTER TABLE tasks DROP FOREIGN KEY fk_task_created_by;
ALTER TABLE tasks DROP COLUMN created_by_id;
