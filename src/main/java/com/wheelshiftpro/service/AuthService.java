package com.wheelshiftpro.service;

import com.wheelshiftpro.dto.request.LoginRequest;
import com.wheelshiftpro.dto.response.AuthResponse;

/**
 * Service for authentication and session context.
 */
public interface AuthService {

    /**
     * Authenticates an employee and issues a JWT.
     *
     * @throws org.springframework.security.authentication.BadCredentialsException
     *         when the email is unknown or the password is wrong (same error for both)
     * @throws com.wheelshiftpro.exception.AccountInactiveException
     *         when the credentials are valid but the account is not ACTIVE
     * @throws com.wheelshiftpro.exception.TooManyLoginAttemptsException
     *         when the client IP or the email has made too many attempts (see {@link LoginAttemptService})
     *
     * @param clientIp the caller's IP address, for rate limiting (may be null)
     */
    AuthResponse login(LoginRequest request, String clientIp);

    /**
     * Exchanges a refresh token for a new session: a fresh access token and the next refresh token. The one used
     * stops working.
     *
     * @throws com.wheelshiftpro.exception.SessionExpiredException (401) when the refresh token is unknown, used,
     *         expired or revoked, or the account is no longer active: the employee has to log in again
     */
    AuthResponse refresh(String refreshToken);

    /** Ends one device's session: its refresh token and its push registration, whichever is given. */
    void logout(com.wheelshiftpro.dto.request.LogoutRequest request);

    /**
     * Builds the session context for the authenticated employee: profile, roles,
     * effective permissions (role + custom), data scopes and token expiry.
     *
     * @param email       the authenticated employee's email
     * @param accessToken the raw JWT used for the request (may be null)
     */
    AuthResponse getSession(String email, String accessToken);

    /**
     * Changes the authenticated employee's password and revokes every token issued before the change
     * (on every device). Returns a new session with a fresh access token, so the caller stays signed in.
     *
     * @throws com.wheelshiftpro.exception.BusinessException {@code INVALID_CURRENT_PASSWORD} when the
     *         current password is wrong, {@code PASSWORD_UNCHANGED} when the new one equals it
     */
    AuthResponse changePassword(Long employeeId, com.wheelshiftpro.dto.request.ChangePasswordRequest request);

    /**
     * Signs the employee out everywhere: every access token issued so far stops working (401
     * {@code TOKEN_REVOKED}), including the one used for this call.
     */
    void logoutAllSessions(Long employeeId);

    /**
     * Updates the authenticated employee's own profile (name, phone, profile image) and returns the
     * refreshed session.
     */
    AuthResponse updateProfile(Long employeeId, com.wheelshiftpro.dto.request.UpdateMyProfileRequest request,
                               String accessToken);
}
