package com.wheelshiftpro.service;

import com.wheelshiftpro.entity.Employee;

import java.time.Instant;

/**
 * Refresh tokens keep the mobile app signed in after the access token expires. Each token works once and is
 * replaced on use; a password change, deactivation or "sign out everywhere" ends all of them.
 */
public interface RefreshTokenService {

    /** A new token; {@code token} is shown to the client once and stored only as a hash. */
    record Issued(Employee employee, String token, Instant expiresAt) {
    }

    /** Starts a session for a device that has just signed in. */
    Issued issue(Employee employee);

    /**
     * Exchanges a token for the next one.
     *
     * @throws com.wheelshiftpro.exception.SessionExpiredException (401) when the token is unknown, expired, revoked,
     *         or was already used; reuse also ends the device's session, because the token may have been stolen
     */
    Issued rotate(String token);

    /** Ends the session the token belongs to; an unknown token is ignored. */
    void revoke(String token);
}
