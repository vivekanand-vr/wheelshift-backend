-- V26__Add_Event_Client_Attendees_Location_Notes.sql
-- Links calendar events to a client and to attending employees, and adds a free-text
-- location and notes.
--
-- Root cause
-- ----------
--   GET /events/client/{id} and GET /events/employee/{id} existed but always returned an
--   empty page because events had no client or employee relationship.
--
-- Changes
-- -------
--   1. events.client_id  (nullable FK → clients; ON DELETE SET NULL so deleting a client
--      never fails because of past appointments)
--   2. events.location   VARCHAR(255), events.notes TEXT
--   3. event_attendees   join table (event ↔ employee). Rows are removed with the event
--      or the employee (ON DELETE CASCADE) so neither delete is blocked.
--
-- Rollback: db/rollbacks/rollback_V26.sql

ALTER TABLE events
    ADD COLUMN client_id BIGINT NULL,
    ADD COLUMN location VARCHAR(255) NULL,
    ADD COLUMN notes TEXT NULL;

ALTER TABLE events
    ADD CONSTRAINT fk_event_client FOREIGN KEY (client_id) REFERENCES clients(id) ON DELETE SET NULL;

CREATE INDEX idx_event_client ON events (client_id);

CREATE TABLE event_attendees (
    event_id    BIGINT NOT NULL,
    employee_id BIGINT NOT NULL,
    PRIMARY KEY (event_id, employee_id),
    CONSTRAINT fk_event_attendee_event FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
    CONSTRAINT fk_event_attendee_employee FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE,
    INDEX idx_event_attendee_employee (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
