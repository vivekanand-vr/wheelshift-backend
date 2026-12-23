-- rollback_V49.sql — manual rollback of V49__Delete_Car_Movements_With_Car.sql
-- Cars with a movement history can no longer be deleted afterwards. History already deleted with a car is not restored.
-- After running, delete the V49 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '49';

ALTER TABLE car_movements DROP FOREIGN KEY fk_movement_car;
ALTER TABLE car_movements
  ADD CONSTRAINT fk_movement_car FOREIGN KEY (car_id) REFERENCES cars (id);
