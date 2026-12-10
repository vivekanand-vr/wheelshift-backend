-- V39__Workflow_Notifications.sql
-- Business workflows now emit notifications (issue 027).
-- reservations.expiry_reminder_sent_at: the "expires within 24 h" reminder goes out once per reservation
-- (cleared when the expiry date changes). Reservations already past their expiry are marked so they are never
-- reminded. Plus IN_APP templates for the event types that had none.

ALTER TABLE reservations
    ADD COLUMN expiry_reminder_sent_at DATETIME NULL COMMENT 'When RESERVATION_EXPIRING went out; NULL = not yet';

UPDATE reservations SET expiry_reminder_sent_at = expiry_date WHERE expiry_date < NOW();

INSERT INTO notification_templates (name, channel, locale, version, subject, content, variables)
VALUES
    ('reservation_cancelled', 'IN_APP', 'en', 1, 'Reservation Cancelled',
     'Reservation #{{reservationId}} for {{clientName}} ({{carModel}}) was cancelled.',
     '["reservationId", "clientName", "carModel"]'),
    ('reservation_expired', 'IN_APP', 'en', 1, 'Reservation Expired',
     'Reservation #{{reservationId}} for {{clientName}} ({{carModel}}) expired; the vehicle is available again.',
     '["reservationId", "clientName", "carModel"]'),
    ('inspection_failed', 'IN_APP', 'en', 1, 'Inspection Failed',
     '{{vehicleType}} #{{vehicleId}} failed inspection #{{inspectionId}}.',
     '["vehicleType", "vehicleId", "inspectionId"]');
