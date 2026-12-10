-- V37__Add_Ledger_Payment_Method.sql
-- The ledger API filters by payment method (/financial-transactions/payment-method/{m}, search ?paymentMethod=)
-- but financial_transactions had no such column, so those queries failed (issue 021; sale_id came in V33).
-- SALE rows copy the method of their sale; other rows may set it on create/update.

ALTER TABLE financial_transactions
    ADD COLUMN payment_method VARCHAR(20) NULL COMMENT 'CASH, LOAN, CHEQUE, ONLINE' AFTER amount,
    ADD INDEX idx_ft_payment_method (payment_method);

UPDATE financial_transactions ft
    JOIN sales s ON s.id = ft.sale_id
SET ft.payment_method = s.payment_method
WHERE ft.payment_method IS NULL;
