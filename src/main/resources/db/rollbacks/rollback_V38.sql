-- rollback_V38.sql — manual rollback of V38__Add_Car_Inspection_Inspector.sql
-- Roll back the application code first: CarInspection maps inspector_id.
-- After running, delete the V38 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '38';

ALTER TABLE car_inspections DROP FOREIGN KEY fk_car_inspection_inspector;
ALTER TABLE car_inspections DROP INDEX idx_car_inspection_inspector;
ALTER TABLE car_inspections DROP COLUMN inspector_id;
