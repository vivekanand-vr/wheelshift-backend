package com.wheelshiftpro.utils;

import com.wheelshiftpro.service.rbac.LocationScope;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * JPA {@link Specification}s that apply an employee's data scopes inside the query (so counts and
 * paging stay correct, unlike filtering a loaded page).
 */
public final class ScopeSpecifications {

    private ScopeSpecifications() {
    }

    /**
     * Restricts an entity with a {@code storageLocation} association to the scope's locations.
     * Records without a location match only when the scope has no INCLUDE restriction.
     */
    public static <T> Specification<T> locationScope(LocationScope scope) {
        return (root, query, cb) -> {
            Join<Object, Object> location = root.join("storageLocation", JoinType.LEFT);
            List<Predicate> predicates = new ArrayList<>();
            if (!scope.includes().isEmpty()) {
                predicates.add(location.get("id").in(scope.includes()));
            }
            if (!scope.excludes().isEmpty()) {
                predicates.add(cb.or(
                        cb.isNull(location.get("id")),
                        cb.not(location.get("id").in(scope.excludes()))));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * Restricts an entity to records whose {@code attribute} association (e.g. {@code assignee},
     * {@code assignedEmployee}) points at the given employee.
     */
    public static <T> Specification<T> assignedTo(String attribute, Long employeeId) {
        return (root, query, cb) -> cb.equal(root.get(attribute).get("id"), employeeId);
    }
}
