-- rollback_V37.sql — manual rollback of V37__Add_Ledger_Payment_Method.sql
-- Roll back the application code first: FinancialTransaction maps payment_method.
-- After running, delete the V37 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '37';

ALTER TABLE financial_transactions DROP INDEX idx_ft_payment_method;
ALTER TABLE financial_transactions DROP COLUMN payment_method;
