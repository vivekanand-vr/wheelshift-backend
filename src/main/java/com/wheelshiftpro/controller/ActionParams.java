package com.wheelshiftpro.controller;

import java.util.function.Function;

/**
 * Resolves action-endpoint inputs during the migration from query parameters to JSON bodies.
 *
 * <p>The JSON body is the supported contract; the legacy query parameter is accepted as a
 * deprecated fallback. When both are present the body wins.
 */
final class ActionParams {

    private ActionParams() {
    }

    /**
     * @param body       the parsed request body (may be null)
     * @param fromBody   extracts the value from the body
     * @param legacy     the deprecated query parameter value (may be null)
     * @param field      field name used in the error message
     * @throws IllegalArgumentException (400) when neither source provides a value
     */
    static <B, T> T require(B body, Function<B, T> fromBody, T legacy, String field) {
        T value = body != null ? fromBody.apply(body) : null;
        if (value == null) {
            value = legacy;
        }
        if (value == null) {
            throw new IllegalArgumentException(
                    "'" + field + "' is required in the JSON request body, e.g. {\"" + field + "\": …}");
        }
        return value;
    }

    /** Like {@link #require} but returns null when neither source provides a value. */
    static <B, T> T optional(B body, Function<B, T> fromBody, T legacy) {
        T value = body != null ? fromBody.apply(body) : null;
        return value != null ? value : legacy;
    }
}
