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
     */
    AuthResponse login(LoginRequest request);

    /**
     * Builds the session context for the authenticated employee: profile, roles,
     * effective permissions (role + custom), data scopes and token expiry.
     *
     * @param email       the authenticated employee's email
     * @param accessToken the raw JWT used for the request (may be null)
     */
    AuthResponse getSession(String email, String accessToken);
}
