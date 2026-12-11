-- V34__Concurrency_Control.sql
-- "One sale per vehicle", "one active reservation per vehicle" and the location counts were enforced only by
-- read-then-write checks, so two concurrent requests could both pass them (issue 018).
--
-- 1. Optimistic locking: cars, motorcycles and reservations get a version column (JPA @Version). Selling or
--    reserving a vehicle updates the vehicle row, so of two concurrent requests for the same vehicle only one
--    commits; the other gets 409 CONCURRENT_MODIFICATION.
-- 2. Database constraints as the last line of defence:
--    - a motorcycle can be sold once (cars already have uk_sale_car);
--    - a vehicle has at most one PENDING/CONFIRMED reservation (a generated key that is NULL for every other
--      status, so finished reservations never collide). The key is VIRTUAL (indexed): MySQL refuses a STORED
--      generated column over car_id/motorcycle_id, whose foreign keys use ON UPDATE CASCADE (error 1215).
--      An earlier draft used STORED and therefore stopped at that statement; on a database where it did, the
--      first four statements had already run: drop the version columns and uk_sale_motorcycle, delete the
--      failed V34 row from flyway_schema_history, then migrate again.
-- Location counts are changed with conditional atomic UPDATEs by the application (no schema change).
--
-- If this migration fails on the unique keys, the data already holds duplicates. Find them with:
--   SELECT motorcycle_id, COUNT(*) FROM sales WHERE motorcycle_id IS NOT NULL GROUP BY motorcycle_id HAVING COUNT(*) > 1;
--   SELECT vehicle_type, car_id, motorcycle_id, COUNT(*) FROM reservations
--     WHERE status IN ('PENDING', 'CONFIRMED') GROUP BY vehicle_type, car_id, motorcycle_id HAVING COUNT(*) > 1;

ALTER TABLE cars ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE motorcycles ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE reservations ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE sales ADD CONSTRAINT uk_sale_motorcycle UNIQUE (motorcycle_id);

ALTER TABLE reservations
    ADD COLUMN active_vehicle_key VARCHAR(48)
        GENERATED ALWAYS AS (CASE WHEN status IN ('PENDING', 'CONFIRMED')
                                  THEN CONCAT(COALESCE(vehicle_type, 'CAR'), ':', COALESCE(car_id, motorcycle_id))
                                  ELSE NULL END) VIRTUAL
        COMMENT 'Set only while the reservation is active; unique per vehicle',
    ADD CONSTRAINT uk_reservation_active_vehicle UNIQUE (active_vehicle_key);
