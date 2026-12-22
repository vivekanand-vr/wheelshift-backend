-- rollback_V46.sql — manual rollback of V46__Add_Refresh_Tokens.sql
-- Roll back the application code first: RefreshToken maps this table. Devices stay signed in until their access
-- token expires, then have to log in again.
-- After running, delete the V46 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '46';

DROP TABLE refresh_tokens;
