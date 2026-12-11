-- V36__Add_Notification_Preference_Time_Zone.sql
-- Quiet hours were compared with the server clock (UTC), so "22:00-08:00" for a user in India was really
-- 03:30-13:30 local time (issue 019). A preference now carries the IANA zone its quiet hours are in;
-- NULL = the company default (notification.default-time-zone).

ALTER TABLE notification_preferences
    ADD COLUMN time_zone VARCHAR(64) NULL COMMENT 'IANA zone of the quiet hours; NULL = company default' AFTER quiet_hours_end;
