-- V43__Allow_Transactions_Without_Vehicle.sql
-- Overheads (rent, salaries, office costs) belong to no vehicle. car_id and motorcycle_id are already nullable
-- (V9, V24); vehicle_type was NOT NULL, so such a row had to claim to be a CAR. Now: no vehicle = NULL type.
-- Still never both vehicles (checked in FinancialTransactionServiceImpl).

ALTER TABLE financial_transactions
    MODIFY COLUMN vehicle_type VARCHAR(20) NULL
    COMMENT 'CAR or MOTORCYCLE; NULL when the transaction belongs to no vehicle';

UPDATE financial_transactions SET vehicle_type = NULL, updated_at = updated_at
WHERE car_id IS NULL AND motorcycle_id IS NULL;
UPDATE financial_transactions SET vehicle_type = 'MOTORCYCLE', updated_at = updated_at
WHERE motorcycle_id IS NOT NULL AND car_id IS NULL;

-- Motorcycle inquiries were saved with the entity's default type CAR
UPDATE inquiries SET vehicle_type = 'MOTORCYCLE', updated_at = updated_at
WHERE motorcycle_id IS NOT NULL AND car_id IS NULL;
