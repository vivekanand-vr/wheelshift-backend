-- V33__Link_Ledger_Rows_To_Sales.sql
-- The SALE ledger row written by the sale workflow had no link to its sale, so editing a sale left the row
-- stale and deleting one removed "every SALE row of the vehicle" (issue 015; the link also backs the
-- by-sale ledger queries of issue 021).
--
-- Back-fill: a vehicle has at most one sale (cars: uk_sale_car; motorcycles: by the service), so each
-- existing SALE row is linked to the sale of its vehicle. Rows of a vehicle with no sale stay unlinked.

ALTER TABLE financial_transactions
    ADD COLUMN sale_id BIGINT NULL AFTER motorcycle_id,
    ADD CONSTRAINT fk_ft_sale FOREIGN KEY (sale_id) REFERENCES sales(id) ON DELETE SET NULL,
    ADD INDEX idx_ft_sale (sale_id);

UPDATE financial_transactions ft
    JOIN sales s ON s.car_id = ft.car_id
SET ft.sale_id = s.id
WHERE ft.transaction_type = 'SALE' AND ft.sale_id IS NULL AND ft.car_id IS NOT NULL;

UPDATE financial_transactions ft
    JOIN (SELECT motorcycle_id, MAX(id) AS sale_id FROM sales WHERE motorcycle_id IS NOT NULL GROUP BY motorcycle_id) s
        ON s.motorcycle_id = ft.motorcycle_id
SET ft.sale_id = s.sale_id
WHERE ft.transaction_type = 'SALE' AND ft.sale_id IS NULL AND ft.motorcycle_id IS NOT NULL;
