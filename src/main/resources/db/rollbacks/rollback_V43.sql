-- rollback_V43.sql — manual rollback of V43__Allow_Transactions_Without_Vehicle.sql
-- Rows without a vehicle get the type CAR again, as before V43. The corrected MOTORCYCLE types are kept: they
-- were wrong before.
-- After running, delete the V43 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '43';

UPDATE financial_transactions SET vehicle_type = 'CAR' WHERE vehicle_type IS NULL;

ALTER TABLE financial_transactions
    MODIFY COLUMN vehicle_type VARCHAR(20) NOT NULL
    COMMENT 'CAR or MOTORCYCLE — must be set explicitly; never left NULL';
