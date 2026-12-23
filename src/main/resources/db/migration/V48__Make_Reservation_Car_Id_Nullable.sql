-- Motorcycle reservations have no car. V1 created reservations.car_id as NOT NULL and V9 added motorcycle_id without
-- relaxing it, so every motorcycle reservation failed. Same change as V24 (financial_transactions) and V25 (sales).
-- "Exactly one of car and motorcycle" is enforced in ReservationServiceImpl.
ALTER TABLE reservations
  MODIFY COLUMN car_id BIGINT NULL
    COMMENT 'FK → cars.id; NULL when the reservation is for a motorcycle';
