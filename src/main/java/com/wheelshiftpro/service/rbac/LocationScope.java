package com.wheelshiftpro.service.rbac;

import java.util.Set;

/**
 * The storage locations an employee is allowed to see, derived from their LOCATION data scopes.
 *
 * <ul>
 *   <li>{@code includes} — when non-empty the employee is limited to these location IDs;
 *       when empty there is no include restriction.</li>
 *   <li>{@code excludes} — location IDs the employee must never see (always wins).</li>
 * </ul>
 * A vehicle without a location is visible only when there is no include restriction.
 */
public record LocationScope(Set<Long> includes, Set<Long> excludes) {

    public LocationScope {
        includes = Set.copyOf(includes);
        excludes = Set.copyOf(excludes);
    }

    public boolean isRestricted() {
        return !includes.isEmpty() || !excludes.isEmpty();
    }

    /**
     * @param locationId the record's storage location, or null for a record with none
     */
    public boolean allows(Long locationId) {
        if (locationId == null) {
            return includes.isEmpty();
        }
        if (excludes.contains(locationId)) {
            return false;
        }
        return includes.isEmpty() || includes.contains(locationId);
    }
}
