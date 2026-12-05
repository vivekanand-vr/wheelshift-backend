package com.wheelshiftpro.utils;

import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.service.rbac.DepartmentScope;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ScopeContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * JPA {@link Specification}s that apply an employee's data scopes inside the query (so counts and
 * paging stay correct, unlike filtering a loaded page). Every builder returns a match-all
 * specification when the part of the scope it handles does not restrict the employee, so builders
 * can be chained freely with {@link Specification#and}.
 */
public final class ScopeSpecifications {

    private ScopeSpecifications() {
    }

    /** Matches every row. */
    public static <T> Specification<T> all() {
        return (root, query, cb) -> cb.conjunction();
    }

    /**
     * Restricts an entity with a {@code storageLocation} association (cars, motorcycles) to the scope's
     * locations. Records without a location match only when the scope has no INCLUDE restriction.
     */
    public static <T> Specification<T> locationScope(LocationScope scope) {
        return (root, query, cb) -> locationPredicate(cb, root.join("storageLocation", JoinType.LEFT).get("id"), scope);
    }

    /** Restricts vehicles (cars, motorcycles) by LOCATION scope; match-all when location is unrestricted. */
    public static <T> Specification<T> vehicles(ScopeContext scope) {
        return scope == null || !scope.restrictsLocation() ? all() : locationScope(scope.location());
    }

    /** Restricts {@code StorageLocation} rows themselves to the employee's locations. */
    public static <T> Specification<T> storageLocations(ScopeContext scope) {
        if (scope == null || !scope.restrictsLocation()) {
            return all();
        }
        return (root, query, cb) -> locationPredicate(cb, root.get("id"), scope.location());
    }

    /**
     * Restricts an entity linked to a vehicle ({@code carAttribute} and/or {@code motorcycleAttribute},
     * either may be null) by that vehicle's storage location. Rows linked to no vehicle always match.
     */
    public static <T> Specification<T> vehicleLocation(ScopeContext scope, String carAttribute, String motorcycleAttribute) {
        if (scope == null || !scope.restrictsLocation()) {
            return all();
        }
        return (root, query, cb) -> {
            List<Expression<Long>> vehicleIds = new ArrayList<>();
            List<Expression<Long>> locationIds = new ArrayList<>();
            for (String attribute : new String[]{carAttribute, motorcycleAttribute}) {
                if (attribute != null) {
                    Join<Object, Object> vehicle = root.join(attribute, JoinType.LEFT);
                    vehicleIds.add(vehicle.get("id"));
                    locationIds.add(vehicle.join("storageLocation", JoinType.LEFT).get("id"));
                }
            }
            Predicate noVehicle = cb.and(vehicleIds.stream().map(cb::isNull).toArray(Predicate[]::new));
            Expression<Long> locationId = locationIds.size() == 1
                    ? locationIds.get(0)
                    : cb.coalesce(locationIds.get(0), locationIds.get(1));
            return cb.or(noVehicle, locationPredicate(cb, locationId, scope.location()));
        };
    }

    /**
     * Restricts an entity to rows whose owning employee ({@code attribute}, e.g. {@code assignee},
     * {@code assignedEmployee}, {@code employee}, {@code inspector}) passes the ASSIGNMENT and DEPARTMENT scopes.
     */
    public static <T> Specification<T> owner(ScopeContext scope, String attribute) {
        if (scope == null || !scope.restrictsOwner()) {
            return all();
        }
        return (root, query, cb) -> ownerPredicate(cb, root.join(attribute, JoinType.LEFT), scope);
    }

    /** Restricts events to those with at least one attendee passing the ASSIGNMENT and DEPARTMENT scopes. */
    public static <T> Specification<T> attendee(ScopeContext scope) {
        if (scope == null || !scope.restrictsOwner()) {
            return all();
        }
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<?> event = sub.correlate(root);
            Join<Object, Object> attendee = event.join("attendees");
            sub.select(attendee.get("id")).where(ownerPredicate(cb, attendee, scope));
            return cb.exists(sub);
        };
    }

    /** Restricts the employee directory by DEPARTMENT scope; the employee always sees their own record. */
    public static <T> Specification<T> employeeDirectory(ScopeContext scope, Long self) {
        if (scope == null || scope.departments() == null || !scope.departments().isRestricted()) {
            return all();
        }
        return (root, query, cb) -> cb.or(
                cb.equal(root.get("id"), self),
                departmentPredicate(cb, root.get("department"), scope.departments()));
    }

    /** Restricts clients to the employee's clients; see {@link #clientRelation(ScopeContext, Function)}. */
    public static <T> Specification<T> clients(ScopeContext scope) {
        return clientRelation(scope, root -> root.get("id"));
    }

    /**
     * Restricts rows by their client under ASSIGNMENT/DEPARTMENT scope. A client is visible when an inquiry
     * or sale of theirs is owned within the scope, or when no inquiry or sale is linked to them yet (a new,
     * unclaimed client).
     *
     * @param clientId the client's ID expressed from the root (e.g. {@code root -> root.get("client").get("id")})
     */
    public static <T> Specification<T> clientRelation(ScopeContext scope, Function<Root<T>, Expression<Long>> clientId) {
        if (scope == null || !scope.restrictsOwner()) {
            return all();
        }
        return (root, query, cb) -> {
            Expression<Long> id = clientId.apply(root);
            Predicate ownedInquiry = cb.exists(linked(query, cb, Inquiry.class, "assignedEmployee", id, scope));
            Predicate ownedSale = cb.exists(linked(query, cb, Sale.class, "employee", id, scope));
            Predicate unclaimed = cb.and(
                    cb.not(cb.exists(linked(query, cb, Inquiry.class, null, id, null))),
                    cb.not(cb.exists(linked(query, cb, Sale.class, null, id, null))));
            return cb.or(ownedInquiry, ownedSale, unclaimed);
        };
    }

    /**
     * Restricts an entity to records whose {@code attribute} association (e.g. {@code assignee},
     * {@code assignedEmployee}) points at the given employee.
     */
    public static <T> Specification<T> assignedTo(String attribute, Long employeeId) {
        return (root, query, cb) -> cb.equal(root.get(attribute).get("id"), employeeId);
    }

    // ---- predicates ----

    private static Predicate locationPredicate(CriteriaBuilder cb, Expression<Long> locationId, LocationScope scope) {
        List<Predicate> predicates = new ArrayList<>();
        if (!scope.includes().isEmpty()) {
            predicates.add(locationId.in(scope.includes()));
        }
        if (!scope.excludes().isEmpty()) {
            predicates.add(cb.or(cb.isNull(locationId), cb.not(locationId.in(scope.excludes()))));
        }
        return cb.and(predicates.toArray(new Predicate[0]));
    }

    private static Predicate ownerPredicate(CriteriaBuilder cb, From<?, ?> owner, ScopeContext scope) {
        List<Predicate> predicates = new ArrayList<>();
        if (scope.assignee() != null) {
            predicates.add(cb.equal(owner.get("id"), scope.assignee()));
        }
        if (scope.departments() != null && scope.departments().isRestricted()) {
            predicates.add(departmentPredicate(cb, owner.get("department"), scope.departments()));
        }
        return cb.and(predicates.toArray(new Predicate[0]));
    }

    private static Predicate departmentPredicate(CriteriaBuilder cb, Path<String> department, DepartmentScope scope) {
        Expression<String> normalized = cb.lower(cb.trim(department));
        List<Predicate> predicates = new ArrayList<>();
        if (!scope.includes().isEmpty()) {
            predicates.add(normalized.in(scope.includes()));
        }
        if (!scope.excludes().isEmpty()) {
            predicates.add(cb.or(cb.isNull(department), cb.not(normalized.in(scope.excludes()))));
        }
        return cb.and(predicates.toArray(new Predicate[0]));
    }

    /** {@code SELECT x.id FROM <type> x WHERE x.client.id = :clientId [AND owner(x.<ownerAttribute>)]} */
    private static Subquery<Long> linked(CriteriaQuery<?> query, CriteriaBuilder cb, Class<?> type,
                                         String ownerAttribute, Expression<Long> clientId, ScopeContext scope) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<?> row = sub.from(type);
        Predicate sameClient = cb.equal(row.get("client").get("id"), clientId);
        sub.select(row.get("id"));
        if (ownerAttribute == null) {
            sub.where(sameClient);
        } else {
            sub.where(sameClient, ownerPredicate(cb, row.join(ownerAttribute, JoinType.LEFT), scope));
        }
        return sub;
    }
}
