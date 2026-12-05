package com.wheelshiftpro.exception;

/**
 * The request is well-formed but refers to something that does not exist or is not allowed as a value
 * (an unknown permission code, a data-scope value that names no storage location, an ACL recipient that
 * does not exist). Mapped to HTTP 422 with {@link #getErrorCode()}.
 */
public class InvalidRequestException extends RuntimeException {

    private final String errorCode;

    public InvalidRequestException(String message, String errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
