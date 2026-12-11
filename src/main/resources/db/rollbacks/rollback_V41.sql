-- rollback_V41.sql — manual rollback of V41__Release_Orphaned_Reserved_Vehicles.sql
-- Puts the vehicles V41 released back to RESERVED (only those still AVAILABLE; a vehicle reserved or sold since
-- keeps its current status) and drops the bookkeeping table.
-- After running, delete the V41 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '41';

UPDATE cars c JOIN v41_released_vehicles v ON v.vehicle_type = 'CAR' AND v.vehicle_id = c.id
SET c.status = 'RESERVED' WHERE c.status = 'AVAILABLE';

UPDATE motorcycles m JOIN v41_released_vehicles v ON v.vehicle_type = 'MOTORCYCLE' AND v.vehicle_id = m.id
SET m.status = 'RESERVED' WHERE m.status = 'AVAILABLE';

DROP TABLE v41_released_vehicles;
