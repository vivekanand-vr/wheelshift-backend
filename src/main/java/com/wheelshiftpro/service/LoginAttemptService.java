package com.wheelshiftpro.service;

/**
 * Throttles {@code POST /api/v1/auth/login} against password guessing.
 *
 * <p>Two limits, both shared by every application instance (Redis):
 * <ul>
 *   <li>per client IP: at most N login attempts (successful or not) per window;</li>
 *   <li>per email: at most M failed attempts per window. A successful login resets the count.</li>
 * </ul>
 */
public interface LoginAttemptService {

    /**
     * Counts this attempt against the IP limit and checks both limits.
     *
     * @throws com.wheelshiftpro.exception.TooManyLoginAttemptsException when either limit is reached
     */
    void checkAllowed(String email, String clientIp);

    /** Records a failed attempt (wrong password or unknown email) for the email. */
    void recordFailure(String email, String clientIp);

    /** Clears the failed-attempt count of the email after a successful login. */
    void recordSuccess(String email);
}
