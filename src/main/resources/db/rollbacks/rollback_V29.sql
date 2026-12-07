-- rollback_V29.sql — manual rollback of V29__Add_Reservation_Status_Fulfilled.sql
-- Roll back the application code first: older code does not know the FULFILLED status.
-- Puts fulfilled reservations back to CONFIRMED (the pre-V29 representation of "fulfilled").
-- After running, delete the V29 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '29';

UPDATE reservations SET status = 'CONFIRMED' WHERE status = 'FULFILLED';
