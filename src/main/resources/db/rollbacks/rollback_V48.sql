-- rollback_V48.sql — manual rollback of V48__Make_Reservation_Car_Id_Nullable.sql
-- Fails while motorcycle reservations exist (they have no car). Decide what to do with those rows first:
--   SELECT id, motorcycle_id, client_id, status FROM reservations WHERE car_id IS NULL;
-- After running, delete the V48 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '48';

ALTER TABLE reservations
  MODIFY COLUMN car_id BIGINT NOT NULL;
