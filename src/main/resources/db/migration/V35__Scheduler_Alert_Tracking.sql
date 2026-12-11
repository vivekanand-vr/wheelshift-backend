-- V35__Scheduler_Alert_Tracking.sql
-- Scheduled alerts repeated (issue 020): every event got its 24 h reminder about twice (an hourly job over a
-- 2-hour window), and a full storage location alerted every manager every hour.
--
-- events: when each reminder went out; the scheduler only picks events without the mark (cleared when the
--         event is rescheduled).
-- storage_locations: the capacity level last alerted for; a new alert needs a threshold crossing or the
--         re-alert cool-down.
--
-- Events that already started are marked as reminded, so nothing in the past is ever picked up.

ALTER TABLE events
    ADD COLUMN reminder_24h_sent_at DATETIME NULL COMMENT 'When the 24 h reminder went out; NULL = not yet',
    ADD COLUMN reminder_1h_sent_at DATETIME NULL COMMENT 'When the 1 h reminder went out; NULL = not yet';

UPDATE events
SET reminder_24h_sent_at = start_time, reminder_1h_sent_at = start_time
WHERE start_time < NOW();

ALTER TABLE storage_locations
    ADD COLUMN last_capacity_alert_level VARCHAR(20) NULL COMMENT 'NEAR_CAPACITY / FULL last alerted; NULL = below threshold',
    ADD COLUMN last_capacity_alert_at DATETIME NULL COMMENT 'When that alert was sent';
