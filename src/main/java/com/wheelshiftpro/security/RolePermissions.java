package com.wheelshiftpro.security;

import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static com.wheelshiftpro.enums.rbac.PermissionCode.*;

/**
 * The role → permission matrix. Roles are fixed ({@link RoleType}) and so are their permissions: this class
 * is the source of truth for authorization ({@link EmployeeUserDetails} builds the authorities from it), and
 * the startup synchroniser mirrors it into {@code role_permissions} so database listings match.
 *
 * <p>SUPER_ADMIN holds every permission. The sets of the other roles reproduce exactly the endpoint access
 * the roles had when endpoints were gated with {@code hasAnyRole(...)}, plus {@code reservations:read} for
 * STORE_MANAGER, who is notified about reservations (see
 * {@code EndpointAccessMatrixTest} and {@code src/test/resources/rbac/endpoint-roles-baseline.csv}).
 * Changing a set changes what that role can do on the server and in {@code allowedActions}.
 */
public final class RolePermissions {

    private static final Map<RoleType, Set<PermissionCode>> MATRIX = new EnumMap<>(RoleType.class);

    static {
        MATRIX.put(RoleType.SUPER_ADMIN, Collections.unmodifiableSet(EnumSet.allOf(PermissionCode.class)));
        MATRIX.put(RoleType.ADMIN, set(
                CARS_READ, CARS_WRITE, CARS_DELETE, MOTORCYCLES_READ,
                MOTORCYCLES_WRITE, MOTORCYCLES_DELETE, INVENTORY_STATISTICS, INVENTORY_VALUE,
                VEHICLE_MODELS_READ, VEHICLE_MODELS_WRITE, VEHICLE_MODELS_DELETE, STORAGE_READ,
                STORAGE_CREATE, STORAGE_UPDATE, STORAGE_DELETE, INSPECTIONS_READ,
                INSPECTIONS_CREATE, INSPECTIONS_UPDATE, INSPECTIONS_DELETE, CLIENTS_READ,
                CLIENTS_WRITE, CLIENTS_DELETE, CLIENTS_STATISTICS, INQUIRIES_READ,
                INQUIRIES_WRITE, INQUIRIES_ASSIGN, INQUIRIES_CONVERT, INQUIRIES_DELETE,
                LEAD_SCORING_READ, RESERVATIONS_READ, RESERVATIONS_WRITE, RESERVATIONS_CONVERT,
                RESERVATIONS_DEPOSIT, SALES_READ, SALES_CREATE, SALES_UPDATE,
                SALES_TOTALS, TRANSACTIONS_READ, TRANSACTIONS_CREATE, EMPLOYEES_LOOKUP,
                EMPLOYEES_READ, EMPLOYEES_WRITE, EMPLOYEES_DELETE, TASKS_READ,
                TASKS_WRITE, TASKS_ASSIGN, TASKS_DELETE, TASKS_STATISTICS,
                EVENTS_READ, EVENTS_WRITE, EVENTS_DELETE, FILES_READ,
                FILES_UPLOAD, FILES_ARCHIVE, FILES_DELETE, FILES_ADMIN,
                DASHBOARDS_ADMIN, DASHBOARDS_SALES, DASHBOARDS_INSPECTOR, DASHBOARDS_FINANCE,
                DASHBOARDS_STORE_MANAGER, NOTIFICATIONS_ADMIN, NOTIFICATION_TEMPLATES_READ, NOTIFICATION_TEMPLATES_WRITE,
                AUDIT_LOGS_READ, RBAC_READ, RBAC_ROLES_ASSIGN, RBAC_SCOPES_MANAGE,
                RBAC_ACL_MANAGE));
        MATRIX.put(RoleType.SALES, set(
                CARS_READ, MOTORCYCLES_READ, VEHICLE_MODELS_READ, STORAGE_READ,
                INSPECTIONS_READ, CLIENTS_READ, CLIENTS_WRITE, INQUIRIES_READ,
                INQUIRIES_WRITE, INQUIRIES_ASSIGN, INQUIRIES_CONVERT, LEAD_SCORING_READ,
                RESERVATIONS_READ, RESERVATIONS_WRITE, RESERVATIONS_CONVERT, RESERVATIONS_DEPOSIT,
                SALES_READ, SALES_CREATE, EMPLOYEES_LOOKUP, TASKS_READ,
                TASKS_WRITE, EVENTS_READ, EVENTS_WRITE, EVENTS_DELETE,
                FILES_READ, FILES_UPLOAD, DASHBOARDS_SALES));
        MATRIX.put(RoleType.INSPECTOR, set(
                CARS_READ, MOTORCYCLES_READ, VEHICLE_MODELS_READ, STORAGE_READ,
                INSPECTIONS_READ, INSPECTIONS_CREATE, INSPECTIONS_UPDATE, CLIENTS_READ,
                EMPLOYEES_LOOKUP, TASKS_READ, TASKS_WRITE, EVENTS_READ,
                FILES_READ, FILES_UPLOAD, DASHBOARDS_INSPECTOR));
        MATRIX.put(RoleType.FINANCE, set(
                CARS_READ, MOTORCYCLES_READ, VEHICLE_MODELS_READ, STORAGE_READ,
                INSPECTIONS_READ, CLIENTS_READ, RESERVATIONS_READ, RESERVATIONS_DEPOSIT,
                SALES_READ, SALES_TOTALS, TRANSACTIONS_READ, TRANSACTIONS_CREATE,
                TRANSACTIONS_UPDATE, EMPLOYEES_LOOKUP, TASKS_READ, TASKS_WRITE,
                EVENTS_READ, FILES_READ, FILES_UPLOAD, DASHBOARDS_FINANCE));
        MATRIX.put(RoleType.STORE_MANAGER, set(
                CARS_READ, CARS_WRITE, MOTORCYCLES_READ, MOTORCYCLES_WRITE,
                INVENTORY_STATISTICS, VEHICLE_MODELS_READ, STORAGE_READ, STORAGE_UPDATE,
                INSPECTIONS_READ, INSPECTIONS_CREATE, CLIENTS_READ, INQUIRIES_READ,
                LEAD_SCORING_READ, RESERVATIONS_READ, EMPLOYEES_LOOKUP, TASKS_READ, TASKS_WRITE,
                TASKS_ASSIGN, TASKS_DELETE, TASKS_STATISTICS, EVENTS_READ,
                EVENTS_WRITE, EVENTS_DELETE, FILES_READ, FILES_UPLOAD,
                FILES_ARCHIVE, DASHBOARDS_STORE_MANAGER));
    }

    private RolePermissions() {
    }

    private static Set<PermissionCode> set(PermissionCode... codes) {
        EnumSet<PermissionCode> set = EnumSet.noneOf(PermissionCode.class);
        Collections.addAll(set, codes);
        return Collections.unmodifiableSet(set);
    }

    /** @return the permissions of {@code role} (empty for an unknown/null role) */
    public static Set<PermissionCode> of(RoleType role) {
        return role == null ? Set.of() : MATRIX.getOrDefault(role, Set.of());
    }

    /** @return true when {@code role} holds {@code permission} through the matrix */
    public static boolean grants(RoleType role, PermissionCode permission) {
        return of(role).contains(permission);
    }

    /** @return the whole matrix, role by role */
    public static Map<RoleType, Set<PermissionCode>> matrix() {
        return Collections.unmodifiableMap(MATRIX);
    }

    /**
     * Effective permission codes: the union of the roles' permissions and the custom grants that are in the
     * catalog (anything else is ignored), sorted.
     */
    public static Set<String> effective(Collection<RoleType> roles, Collection<String> customPermissionCodes) {
        Set<String> codes = new TreeSet<>();
        roles.forEach(role -> of(role).forEach(p -> codes.add(p.code())));
        customPermissionCodes.forEach(c -> PermissionCode.fromCode(c).ifPresent(p -> codes.add(p.code())));
        return codes;
    }
}
