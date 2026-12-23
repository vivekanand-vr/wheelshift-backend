-- A car that was ever moved could not be deleted: its movement history still referenced it. The history now goes with
-- the car, as it already does for motorcycles (V10). Reserved, sold and transacted cars stay protected in the service.
ALTER TABLE car_movements DROP FOREIGN KEY fk_movement_car;
ALTER TABLE car_movements
  ADD CONSTRAINT fk_movement_car FOREIGN KEY (car_id) REFERENCES cars (id) ON DELETE CASCADE;
