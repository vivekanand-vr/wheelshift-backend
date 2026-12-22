-- V46__Add_Refresh_Tokens.sql
-- Long-lived sessions for the mobile app. A row is one single-use refresh token; every use replaces it with a new
-- one of the same family (one family = one signed-in device). Only the SHA-256 hash of the token is stored.
-- token_version ties the row to employees.token_version, so a password change, deactivation or "sign out
-- everywhere" ends refresh tokens exactly like access tokens.

CREATE TABLE refresh_tokens (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    employee_id BIGINT NOT NULL,
    token_hash VARCHAR(64) NOT NULL COMMENT 'hex SHA-256 of the refresh token',
    family_id VARCHAR(36) NOT NULL COMMENT 'UUID shared by the tokens of one signed-in device',
    token_version INT NOT NULL COMMENT 'employees.token_version when the token was issued',
    expires_at DATETIME NOT NULL,
    used_at DATETIME NULL COMMENT 'when it was exchanged for a new one; NULL = still usable',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_employee FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE,
    INDEX idx_refresh_token_family (family_id),
    INDEX idx_refresh_token_employee_expires (employee_id, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
