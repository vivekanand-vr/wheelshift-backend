-- V44__Release_Test_Drive_Cars.sql
-- Until now a TEST_DRIVE event set its car to RESERVED and nothing ever released it. Test drives no longer
-- reserve cars; this one-off repair sets every RESERVED car without an active reservation back to AVAILABLE
-- (the same rule as V41, for cars stuck since then).
--
-- Dry run (what will change):
--   SELECT c.id, c.vin_number FROM cars c WHERE c.status = 'RESERVED' AND NOT EXISTS (SELECT 1 FROM reservations r
--     WHERE r.car_id = c.id AND r.status IN ('PENDING', 'CONFIRMED'));
--
-- The repaired cars are recorded in v44_released_cars so rollback_V44.sql can restore them exactly.

CREATE TABLE v44_released_cars (
    car_id BIGINT NOT NULL PRIMARY KEY,
    released_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO v44_released_cars (car_id)
SELECT c.id FROM cars c
WHERE c.status = 'RESERVED'
  AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.car_id = c.id AND r.status IN ('PENDING', 'CONFIRMED'));

UPDATE cars c JOIN v44_released_cars v ON v.car_id = c.id
SET c.status = 'AVAILABLE';
