-- rollback_V28.sql — manual rollback of V28__Add_Employee_Token_Version.sql
-- Roll back the application code first: the Employee entity maps token_version, so an application
-- with that mapping fails schema validation once the column is gone.
-- After running, delete the V28 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '28';

ALTER TABLE employees DROP COLUMN token_version;
