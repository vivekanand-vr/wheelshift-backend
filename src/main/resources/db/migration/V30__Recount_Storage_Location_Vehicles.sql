-- V30__Recount_Storage_Location_Vehicles.sql
-- Recomputes storage_locations.current_car_count / current_motorcycle_count from the vehicles in stock.
--
-- The counts had drifted: motorcycle sales never freed their slot (the code relied on the V19 triggers that
-- V20 dropped), deleting a sale never took the slot back, and sold vehicles could be moved. From this version
-- on every change goes through StorageLocationOccupancy, which uses the same rule as this query: a vehicle
-- occupies its location unless it is SOLD (or, for motorcycles, EXPORTED).
--
-- The new counts are never higher than the true number of vehicles at a location, so the CHECK
-- chk_capacity_total (count <= capacity) holds as long as capacity checks were applied when vehicles arrived.

UPDATE storage_locations sl
SET
  current_car_count = (
    SELECT COUNT(*) FROM cars c
    WHERE c.storage_location_id = sl.id AND c.status <> 'SOLD'
  ),
  current_motorcycle_count = (
    SELECT COUNT(*) FROM motorcycles m
    WHERE m.storage_location_id = sl.id AND m.status NOT IN ('SOLD', 'EXPORTED')
  );
