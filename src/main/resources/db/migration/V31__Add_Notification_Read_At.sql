-- V31__Add_Notification_Read_At.sql
-- notification_jobs.sent_at meant both "delivered" (set by the Kafka consumer and the digest job) and "read"
-- (set by mark-as-read, used for unread counts), so every delivered notification counted as read at once.
-- Read state now has its own column; sent_at/status describe delivery only.
--
-- Back-fill: existing rows cannot tell delivered from read, so every row with sent_at is treated as read
-- (read_at = sent_at). This avoids presenting the whole history as unread after the upgrade; notifications
-- created from now on are unread until the recipient opens them.

ALTER TABLE notification_jobs
    ADD COLUMN read_at DATETIME NULL COMMENT 'When the recipient read it; NULL = unread' AFTER sent_at;

UPDATE notification_jobs SET read_at = sent_at WHERE sent_at IS NOT NULL;

CREATE INDEX idx_notification_jobs_unread ON notification_jobs (recipient_type, recipient_id, channel, read_at);
