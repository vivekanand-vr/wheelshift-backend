-- rollback_V26.sql — manual rollback of V26__Add_Event_Client_Attendees_Location_Notes.sql
-- WARNING: drops event attendees, event clients, locations and notes permanently.
-- After running, delete the V26 row from flyway_schema_history:
--   DELETE FROM flyway_schema_history WHERE version = '26';

DROP TABLE IF EXISTS event_attendees;

ALTER TABLE events DROP FOREIGN KEY fk_event_client;
DROP INDEX idx_event_client ON events;

ALTER TABLE events
    DROP COLUMN client_id,
    DROP COLUMN location,
    DROP COLUMN notes;
