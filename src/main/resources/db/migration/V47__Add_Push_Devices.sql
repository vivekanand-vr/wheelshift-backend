-- V47__Add_Push_Devices.sql
-- Phones registered for push notifications (channel PUSH, already allowed by the V6 columns). One row per app
-- installation; the push token moves to whoever signed in on the phone last. token_version works as in
-- refresh_tokens: a phone whose session was revoked gets no more pushes until it registers again.

CREATE TABLE push_devices (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    employee_id BIGINT NOT NULL,
    token VARCHAR(1024) NOT NULL COMMENT 'Firebase Cloud Messaging registration token',
    token_hash VARCHAR(64) NOT NULL COMMENT 'hex SHA-256 of token (the token is too long for a unique key)',
    platform VARCHAR(10) NOT NULL COMMENT 'ANDROID or IOS',
    device_name VARCHAR(128) NULL,
    token_version INT NOT NULL COMMENT 'employees.token_version when the device registered',
    registered_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_push_device_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_push_device_employee FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE,
    INDEX idx_push_device_employee (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
