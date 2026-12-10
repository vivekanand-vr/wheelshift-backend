-- V38__Add_Car_Inspection_Inspector.sql
-- Car inspections only had a free-text inspector_name, so GET /car-inspections/employee/{id} always returned
-- an empty page (issue 023). They now link to the employee who recorded them (motorcycle inspections already
-- have inspector_id). inspector_name is kept for history.
--
-- Back-fill: an existing row is linked when its inspector_name matches exactly one employee's name.

ALTER TABLE car_inspections
    ADD COLUMN inspector_id BIGINT NULL AFTER inspection_date,
    ADD CONSTRAINT fk_car_inspection_inspector FOREIGN KEY (inspector_id) REFERENCES employees(id) ON DELETE SET NULL,
    ADD INDEX idx_car_inspection_inspector (inspector_id);

UPDATE car_inspections ci
    JOIN (SELECT name, MIN(id) AS id FROM employees GROUP BY name HAVING COUNT(*) = 1) e
        ON e.name = ci.inspector_name
SET ci.inspector_id = e.id
WHERE ci.inspector_id IS NULL;
