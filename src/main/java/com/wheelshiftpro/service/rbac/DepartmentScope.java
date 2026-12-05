package com.wheelshiftpro.service.rbac;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The departments whose records an employee may see, derived from their DEPARTMENT data scopes.
 * Department names are compared case-insensitively ({@code Employee.department} is free text).
 *
 * <ul>
 *   <li>{@code includes}: when non-empty, only records owned by employees in these departments.</li>
 *   <li>{@code excludes}: departments that are never visible (always wins).</li>
 * </ul>
 * A record whose owner has no department (or no owner) is visible only when there is no include restriction.
 */
public record DepartmentScope(Set<String> includes, Set<String> excludes) {

    public DepartmentScope {
        includes = normalize(includes);
        excludes = normalize(excludes);
    }

    public boolean isRestricted() {
        return !includes.isEmpty() || !excludes.isEmpty();
    }

    /**
     * @param department the owning employee's department, or null when unknown / no owner
     */
    public boolean allows(String department) {
        if (department == null || department.isBlank()) {
            return includes.isEmpty();
        }
        String key = normalize(department);
        if (excludes.contains(key)) {
            return false;
        }
        return includes.isEmpty() || includes.contains(key);
    }

    public static String normalize(String department) {
        return department.trim().toLowerCase(Locale.ROOT);
    }

    private static Set<String> normalize(Set<String> values) {
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(DepartmentScope::normalize)
                .collect(Collectors.toUnmodifiableSet());
    }
}
