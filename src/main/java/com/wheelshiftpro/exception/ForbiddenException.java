package com.wheelshiftpro.exception;

/**
 * The caller is authenticated but may not perform the operation on this specific resource
 * (ownership, record-level ACL or data-scope denial). Mapped to HTTP 403 with {@link #getErrorCode()}.
 */
public class ForbiddenException extends RuntimeException {

    private final String errorCode;

    public ForbiddenException(String message, String errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
