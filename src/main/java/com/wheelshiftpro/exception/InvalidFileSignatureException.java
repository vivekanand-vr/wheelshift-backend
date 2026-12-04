package com.wheelshiftpro.exception;

/**
 * Thrown when a signed file URL has an invalid signature or has expired.
 */
public class InvalidFileSignatureException extends RuntimeException {
    public InvalidFileSignatureException(String message) {
        super(message);
    }
}
