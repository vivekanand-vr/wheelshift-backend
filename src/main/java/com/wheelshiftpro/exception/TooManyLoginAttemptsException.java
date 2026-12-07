package com.wheelshiftpro.exception;

import lombok.Getter;

/**
 * Login refused because too many attempts came from the client's IP address, or too many failed attempts
 * were made for the email. Answered with 429 {@code TOO_MANY_LOGIN_ATTEMPTS} and a {@code Retry-After} header.
 */
@Getter
public class TooManyLoginAttemptsException extends RuntimeException {

    /** Seconds until the caller may try again. */
    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
