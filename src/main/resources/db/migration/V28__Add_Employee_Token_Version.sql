-- V28__Add_Employee_Token_Version.sql
-- Server-side revocation of access tokens (JWTs).
--
-- Every token carries the employee's token_version in a "ver" claim. JwtAuthenticationFilter rejects a
-- token whose "ver" differs from the current value with 401 TOKEN_REVOKED. The version is incremented
-- when the employee changes their password, an admin sets a new password, the account is set to
-- INACTIVE/SUSPENDED, or the employee calls POST /api/v1/auth/logout-all.
--
-- Tokens issued before this migration have no "ver" claim; they are treated as version 0, so existing
-- sessions keep working until the first revocation.

ALTER TABLE employees
    ADD COLUMN token_version INT NOT NULL DEFAULT 0
        COMMENT 'Incremented to revoke every access token issued before the change';
