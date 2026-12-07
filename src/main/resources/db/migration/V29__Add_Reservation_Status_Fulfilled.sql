-- V29__Add_Reservation_Status_Fulfilled.sql
-- A sale used to leave the reservations it consumed in CONFIRMED (there was no "fulfilled" status), so they
-- still looked active: cancelling one set the SOLD vehicle back to AVAILABLE, and the expiry job marked them
-- EXPIRED. Reservations now get status FULFILLED when a sale consumes them (reservations.status is
-- VARCHAR(20), so no schema change is needed).
--
-- Data fix: every reservation still PENDING or CONFIRMED whose vehicle is SOLD was consumed by that sale.

UPDATE reservations r
   SET r.status = 'FULFILLED'
 WHERE r.status IN ('PENDING', 'CONFIRMED')
   AND (
        (r.car_id IS NOT NULL AND EXISTS (SELECT 1 FROM cars c WHERE c.id = r.car_id AND c.status = 'SOLD'))
     OR (r.motorcycle_id IS NOT NULL
         AND EXISTS (SELECT 1 FROM motorcycles m WHERE m.id = r.motorcycle_id AND m.status = 'SOLD'))
   );
