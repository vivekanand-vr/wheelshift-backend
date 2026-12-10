-- rollback_V20.sql — best-effort manual rollback of V20__Split_Vehicle_Count_By_Type.sql
-- Recreates storage_locations.current_vehicle_count from the two per-type columns and restores its CHECK
-- constraints. The V19 triggers are NOT recreated: rolling back V20 alone leaves the counts unmaintained by the
-- database, and the application code of that era expected triggers. Re-run V19's trigger DDL by hand only if you
-- also roll the application back to before V20.
-- Roll back V30 first (it only recounts; nothing to undo) and the application code.
-- After running, delete the V20 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '20';

ALTER TABLE storage_locations
    ADD COLUMN current_vehicle_count INT NOT NULL DEFAULT 0;

UPDATE storage_locations SET current_vehicle_count = current_car_count + current_motorcycle_count;

ALTER TABLE storage_locations
    DROP CHECK chk_capacity_total,
    DROP CHECK chk_car_count_non_negative,
    DROP CHECK chk_moto_count_non_negative;

ALTER TABLE storage_locations
    DROP COLUMN current_car_count,
    DROP COLUMN current_motorcycle_count;

ALTER TABLE storage_locations
    ADD CONSTRAINT chk_capacity CHECK (current_vehicle_count <= total_capacity),
    ADD CONSTRAINT chk_vehicle_count_positive CHECK (current_vehicle_count >= 0);
