-- rollback_V33.sql — manual rollback of V33__Link_Ledger_Rows_To_Sales.sql
-- Roll back the application code first: the FinancialTransaction entity maps sale_id.
-- After running, delete the V33 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '33';

ALTER TABLE financial_transactions DROP FOREIGN KEY fk_ft_sale;
ALTER TABLE financial_transactions DROP INDEX idx_ft_sale;
ALTER TABLE financial_transactions DROP COLUMN sale_id;
