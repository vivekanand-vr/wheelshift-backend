-- rollback_V27.sql — manual rollback of V27__Allow_Repeat_Reservations_Per_Car.sql
-- V27 allowed a car to be reserved again after an earlier reservation ended (it dropped uk_reservation_car).
-- Restoring the unique index FAILS while any car has more than one reservation row.
--
-- STEP 0 (pre-check, run first and keep the output):
--   SELECT car_id, COUNT(*) AS reservations
--   FROM reservations WHERE car_id IS NOT NULL
--   GROUP BY car_id HAVING COUNT(*) > 1;
-- For every car listed, archive (e.g. INSERT INTO a backup table) and delete all but ONE reservation row —
-- keep the active (PENDING/CONFIRMED) or the latest one. Decide with the business owner; this loses history.
-- Also roll back V34 first (its active-reservation unique key covers the same need).
--
-- After running, delete the V27 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '27';

ALTER TABLE reservations ADD UNIQUE INDEX uk_reservation_car (car_id);
ALTER TABLE reservations DROP INDEX idx_reservation_car;
