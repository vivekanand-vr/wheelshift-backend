package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.enums.rbac.ResourceType;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * Applies the <b>current employee's</b> data scopes (and record-level ACL exceptions) to business queries.
 *
 * <p>Semantics (see {@code docs/rbac/README.md}):
 * <ul>
 *   <li>SUPER_ADMIN and callers without an authenticated employee (schedulers, internal calls) are never restricted.</li>
 *   <li><b>LOCATION</b> scope limits cars and motorcycles to the employee's storage locations
 *       ({@link LocationScope}).</li>
 *   <li><b>ASSIGNMENT</b> scope (any INCLUDE entry, conventionally {@code OWN}) limits owned records
 *       (inquiries, tasks, sales, events) to the employee's own, and clients and
 *       reservations to the employee's clients.</li>
 *   <li><b>DEPARTMENT</b> scope limits owned records to owners in the listed departments, and the
 *       employee directory to those departments.</li>
 *   <li>A record-level ACL grant (READ or higher) on a specific record always lets the employee see it,
 *       even outside their scope.</li>
 * </ul>
 * The {@code Optional} results are empty when no restriction applies.
 */
public interface DataScopeFilter {

    /**
     * Every restriction of the current employee in one object (resolved with one lookup per scope type).
     *
     * @return empty when the employee is not restricted at all (or is SUPER_ADMIN / not an employee call)
     */
    Optional<ScopeContext> restriction();

    /**
     * Fails with 403 {@code DATA_SCOPE_DENIED} when the employee is restricted, {@code visible} is false for
     * their scope, and no ACL grants READ on the record. Does nothing for unrestricted employees.
     *
     * @param visible      evaluated only for restricted employees
     * @param resourceType used for the ACL exception; null skips the ACL check
     * @param resourceId   the record ID for the ACL exception
     */
    void check(Predicate<ScopeContext> visible, ResourceType resourceType, Long resourceId);

    /** @return the department restriction of the current employee, or empty when unrestricted */
    Optional<DepartmentScope> departmentRestriction();

    /** @return the location restriction of the current employee, or empty when unrestricted */
    Optional<LocationScope> locationRestriction();

    /** @return the current employee's ID when they are limited to records assigned to them, else empty */
    Optional<Long> assignmentRestriction();

    /**
     * Fails with 403 {@code DATA_SCOPE_DENIED} unless the record's location is within the employee's
     * location scope or an ACL grants READ on it.
     *
     * @param locationId   the record's storage location (null = none)
     * @param resourceType used for the ACL exception; null skips the ACL check
     * @param resourceId   the record ID for the ACL exception
     */
    void assertLocationAllowed(Long locationId, ResourceType resourceType, Long resourceId);

    /**
     * Fails with 403 {@code DATA_SCOPE_DENIED} unless the record is assigned to the current employee
     * (when they have an ASSIGNMENT scope) or an ACL grants READ on it.
     *
     * @param assignedEmployeeId the employee the record is assigned to (null = unassigned)
     * @param resourceType       used for the ACL exception; null skips the ACL check
     * @param resourceId         the record ID for the ACL exception
     */
    void assertAssignedToCurrentEmployee(Long assignedEmployeeId, ResourceType resourceType, Long resourceId);
}
