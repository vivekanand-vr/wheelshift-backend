-- A car can be reserved again after an earlier reservation was cancelled, expired or fulfilled.
-- Only one ACTIVE (PENDING/CONFIRMED) reservation per vehicle is allowed; ReservationServiceImpl enforces it.
-- The unique index also backs fk_reservation_car, so add a plain index before dropping it.
ALTER TABLE reservations ADD INDEX idx_reservation_car (car_id);
ALTER TABLE reservations DROP INDEX uk_reservation_car;
