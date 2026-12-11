package com.wheelshiftpro.service;

import com.wheelshiftpro.entity.Employee;

/**
 * Forgotten-password reset and new-employee invitation (issue 025). Both email a single-use link whose token is
 * stored hashed; using it sets the password, revokes the employee's sessions and invalidates their other links.
 */
public interface PasswordResetService {

    /**
     * Emails a reset link (valid {@code auth.password-reset.ttl-minutes}) when {@code email} belongs to an ACTIVE
     * employee. Always completes normally, so the response never reveals whether the email exists.
     *
     * @throws com.wheelshiftpro.exception.TooManyLoginAttemptsException when the rate limit is reached
     */
    void requestReset(String email, String clientIp);

    /**
     * Sets the password from a reset or invitation token.
     *
     * @throws com.wheelshiftpro.exception.BusinessException 409 {@code INVALID_RESET_TOKEN} for an unknown,
     *                                                       used or expired token
     */
    void resetPassword(String token, String newPassword, String clientIp);

    /** Emails a new employee a link to set their own password (valid {@code auth.invitation.ttl-hours}). */
    void sendInvitation(Employee employee);
}
