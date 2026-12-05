package com.wheelshiftpro.enums.rbac;

import java.util.Arrays;
import java.util.List;

/**
 * Enum representing access levels in ACL entries.
 *
 * <p>Levels are ordered {@code READ < WRITE < ADMIN}: a grant of a higher level also satisfies
 * every lower requirement. Do not compare the stored strings in queries (alphabetically
 * {@code ADMIN < READ < WRITE}); use {@link #atLeast(AccessLevel)} instead.
 */
public enum AccessLevel {
    /**
     * Read-only access
     */
    READ,

    /**
     * Read and write access
     */
    WRITE,

    /**
     * Full administrative access
     */
    ADMIN;

    /**
     * @return true when this (granted) level satisfies the {@code required} level
     */
    public boolean satisfies(AccessLevel required) {
        return ordinal() >= required.ordinal();
    }

    /**
     * @return every level that satisfies {@code required}, e.g. {@code atLeast(WRITE) = [WRITE, ADMIN]}
     */
    public static List<AccessLevel> atLeast(AccessLevel required) {
        return Arrays.stream(values()).filter(level -> level.satisfies(required)).toList();
    }
}
