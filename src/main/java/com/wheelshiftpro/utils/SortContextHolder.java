package com.wheelshiftpro.utils;

import java.util.List;

/**
 * Holds the raw {@code sort} query parameters of the current HTTP request.
 *
 * <p>Populated by {@code SortParameterFilter} and read by {@link PageRequests}, so every
 * paginated endpoint supports {@code ?sort=field,asc|desc} (repeatable) without each
 * service method having to accept a sort argument. Outside an HTTP request (schedulers,
 * Kafka consumers) the holder is empty and services fall back to their default sort.
 */
public final class SortContextHolder {

    private static final ThreadLocal<List<String>> SORT_PARAMS = new ThreadLocal<>();

    private SortContextHolder() {
    }

    public static void set(List<String> sortParams) {
        if (sortParams == null || sortParams.isEmpty()) {
            SORT_PARAMS.remove();
        } else {
            SORT_PARAMS.set(List.copyOf(sortParams));
        }
    }

    public static List<String> get() {
        List<String> params = SORT_PARAMS.get();
        return params == null ? List.of() : params;
    }

    public static void clear() {
        SORT_PARAMS.remove();
    }
}
