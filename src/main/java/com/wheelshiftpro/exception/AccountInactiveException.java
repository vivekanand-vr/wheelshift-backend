package com.wheelshiftpro.exception;

/**
 * Thrown when an employee with valid credentials tries to log in
 * while their account is INACTIVE or SUSPENDED.
 */
public class AccountInactiveException extends RuntimeException {
    public AccountInactiveException(String message) {
        super(message);
    }
}
