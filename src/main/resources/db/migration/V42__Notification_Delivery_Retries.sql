-- V42__Notification_Delivery_Retries.sql
-- Delivery failures were only logged, so a job could stay PENDING forever (issues 037 / 039). Failed sends and
-- failed deliveries now set FAILED with retries/last_error, and a re-publisher retries them (and jobs stuck in
-- PENDING) with back-off, ending in CANCELLED. last_attempt_at records the re-publisher's last hand-off.

ALTER TABLE notification_jobs
    ADD COLUMN last_attempt_at DATETIME NULL COMMENT 'Last re-publish to Kafka; NULL = only the first publish' AFTER last_error;

CREATE INDEX idx_notification_jobs_retry ON notification_jobs (status, retries, updated_at);
CREATE INDEX idx_notification_jobs_stuck ON notification_jobs (status, created_at);
