-- rollback_V34.sql — manual rollback of V34__Concurrency_Control.sql
-- Roll back the application code first: Car, Motorcycle and Reservation map the version column.
-- After running, delete the V34 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '34';

ALTER TABLE reservations DROP INDEX uk_reservation_active_vehicle;
ALTER TABLE reservations DROP COLUMN active_vehicle_key;
ALTER TABLE sales DROP INDEX uk_sale_motorcycle;
ALTER TABLE reservations DROP COLUMN version;
ALTER TABLE motorcycles DROP COLUMN version;
ALTER TABLE cars DROP COLUMN version;
