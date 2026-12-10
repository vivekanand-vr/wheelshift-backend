-- V40__Add_Password_Reset_Tokens.sql
-- Forgotten-password reset and new-employee invitations (issue 025). A row is one single-use emailed link;
-- only the SHA-256 hash of the token is stored. Rows go with their employee.

CREATE TABLE password_reset_tokens (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    employee_id BIGINT NOT NULL,
    token_hash CHAR(64) NOT NULL COMMENT 'hex SHA-256 of the emailed token',
    purpose VARCHAR(10) NOT NULL COMMENT 'RESET or INVITE',
    expires_at DATETIME NOT NULL,
    used_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_password_reset_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_employee FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE,
    INDEX idx_password_reset_employee (employee_id),
    INDEX idx_password_reset_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
