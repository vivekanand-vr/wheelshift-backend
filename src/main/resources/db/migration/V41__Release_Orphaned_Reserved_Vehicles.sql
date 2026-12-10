-- V41__Release_Orphaned_Reserved_Vehicles.sql
-- Until issue 036 was fixed, the reservation expiry job set reservations to EXPIRED without releasing the
-- vehicle, so vehicles stayed RESERVED with no active reservation: they could not be reserved, sold through a
-- reservation or deleted. This one-off repair sets every such car and motorcycle back to AVAILABLE.
--
-- Dry run (what will change):
--   SELECT 'CAR', c.id FROM cars c WHERE c.status = 'RESERVED' AND NOT EXISTS (SELECT 1 FROM reservations r
--     WHERE r.car_id = c.id AND r.status IN ('PENDING', 'CONFIRMED'))
--   UNION ALL
--   SELECT 'MOTORCYCLE', m.id FROM motorcycles m WHERE m.status = 'RESERVED' AND NOT EXISTS (SELECT 1 FROM reservations r
--     WHERE r.motorcycle_id = m.id AND r.status IN ('PENDING', 'CONFIRMED'));
--
-- The repaired rows are recorded in v41_released_vehicles so rollback_V41.sql can restore them exactly.

CREATE TABLE v41_released_vehicles (
    vehicle_type VARCHAR(20) NOT NULL,
    vehicle_id BIGINT NOT NULL,
    released_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (vehicle_type, vehicle_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO v41_released_vehicles (vehicle_type, vehicle_id)
SELECT 'CAR', c.id FROM cars c
WHERE c.status = 'RESERVED'
  AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.car_id = c.id AND r.status IN ('PENDING', 'CONFIRMED'));

INSERT INTO v41_released_vehicles (vehicle_type, vehicle_id)
SELECT 'MOTORCYCLE', m.id FROM motorcycles m
WHERE m.status = 'RESERVED'
  AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.motorcycle_id = m.id AND r.status IN ('PENDING', 'CONFIRMED'));

UPDATE cars c JOIN v41_released_vehicles v ON v.vehicle_type = 'CAR' AND v.vehicle_id = c.id
SET c.status = 'AVAILABLE';

UPDATE motorcycles m JOIN v41_released_vehicles v ON v.vehicle_type = 'MOTORCYCLE' AND v.vehicle_id = m.id
SET m.status = 'AVAILABLE';
