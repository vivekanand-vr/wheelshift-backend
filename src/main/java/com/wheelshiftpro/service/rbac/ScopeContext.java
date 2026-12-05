package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.StorageLocation;

import java.util.Objects;

/**
 * Every data-scope restriction of the current employee, resolved once. Each part is null when that
 * scope type does not restrict them. Records are visible only when they pass <b>every</b> part that
 * applies to their module:
 *
 * <ul>
 *   <li>{@code location}: records tied to a vehicle follow the vehicle's storage location. Records tied
 *       to no vehicle are not location-bound.</li>
 *   <li>{@code assignee}: records with an owner (inquiry assignee, task assignee, sale employee,
 *       event attendee) must be owned by this employee; clients and reservations must belong to the
 *       employee's clients.</li>
 *   <li>{@code departments}: the owner must belong to an allowed department.</li>
 * </ul>
 * See {@code docs/rbac/README.md} §6 for the module-by-module table.
 */
public record ScopeContext(LocationScope location, Long assignee, DepartmentScope departments) {

    public boolean restrictsLocation() {
        return location != null && location.isRestricted();
    }

    public boolean restrictsOwner() {
        return assignee != null || (departments != null && departments.isRestricted());
    }

    // ---- in-memory checks, for records already loaded (by-id reads, dashboards) ----

    /** @param locationId a storage location ID (null = none) */
    public boolean allowsLocation(Long locationId) {
        return !restrictsLocation() || location.allows(locationId);
    }

    /** True when the record is tied to no vehicle, or its vehicle's location is in scope. */
    public boolean allowsVehicle(Car car, Motorcycle motorcycle) {
        if (!restrictsLocation() || (car == null && motorcycle == null)) {
            return true;
        }
        StorageLocation where = car != null ? car.getStorageLocation() : motorcycle.getStorageLocation();
        return location.allows(where != null ? where.getId() : null);
    }

    /** True when the owner passes the assignment and department scopes (null owner = unowned). */
    public boolean allowsOwner(Employee owner) {
        if (assignee != null && (owner == null || !Objects.equals(assignee, owner.getId()))) {
            return false;
        }
        return departments == null || departments.allows(owner != null ? owner.getDepartment() : null);
    }
}
