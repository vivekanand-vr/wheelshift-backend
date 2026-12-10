-- rollback_V40.sql — manual rollback of V40__Add_Password_Reset_Tokens.sql
-- Roll back the application code first: PasswordResetToken maps this table. Open reset/invitation links stop working.
-- After running, delete the V40 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '40';

DROP TABLE password_reset_tokens;
