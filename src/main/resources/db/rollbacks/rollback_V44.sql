-- rollback_V44.sql — manual rollback of V44__Release_Test_Drive_Cars.sql
-- Puts the cars V44 released back to RESERVED (only those still AVAILABLE; a car reserved or sold since keeps its
-- current status) and drops the bookkeeping table.
-- After running, delete the V44 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '44';

UPDATE cars c JOIN v44_released_cars v ON v.car_id = c.id
SET c.status = 'RESERVED' WHERE c.status = 'AVAILABLE';

DROP TABLE v44_released_cars;
