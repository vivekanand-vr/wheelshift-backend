package com.wheelshiftpro.security;

/**
 * Permission codes ({@code resource:action}) as compile-time constants, for use in
 * {@code @PreAuthorize} expressions so a typo is a compile error rather than a silently closed endpoint:
 *
 * <pre>{@code
 * @PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "') or @recordAccess.canWrite('CAR', #id)")
 * }</pre>
 *
 * <p>Every constant has a matching {@link com.wheelshiftpro.enums.rbac.PermissionCode} entry (with its
 * description); {@link RolePermissions} says which roles hold it. Add a constant here, an entry there, and
 * the roles in the matrix — the startup synchroniser writes the catalog and matrix to the database.
 * See docs/rbac/README.md.
 */
public final class Perm {

    private Perm() {
    }

    // ── Vehicles ──────────────────────────────────────────────────────────────
    public static final String CARS_READ = "cars:read";
    public static final String CARS_WRITE = "cars:write";
    public static final String CARS_DELETE = "cars:delete";
    public static final String MOTORCYCLES_READ = "motorcycles:read";
    public static final String MOTORCYCLES_WRITE = "motorcycles:write";
    public static final String MOTORCYCLES_DELETE = "motorcycles:delete";
    public static final String INVENTORY_STATISTICS = "inventory:statistics";
    public static final String INVENTORY_VALUE = "inventory:value";
    public static final String VEHICLE_MODELS_READ = "vehicle-models:read";
    public static final String VEHICLE_MODELS_WRITE = "vehicle-models:write";
    public static final String VEHICLE_MODELS_DELETE = "vehicle-models:delete";

    // ── Storage ───────────────────────────────────────────────────────────────
    public static final String STORAGE_READ = "storage:read";
    public static final String STORAGE_CREATE = "storage:create";
    public static final String STORAGE_UPDATE = "storage:update";
    public static final String STORAGE_DELETE = "storage:delete";

    // ── Inspections ───────────────────────────────────────────────────────────
    public static final String INSPECTIONS_READ = "inspections:read";
    public static final String INSPECTIONS_CREATE = "inspections:create";
    public static final String INSPECTIONS_UPDATE = "inspections:update";
    public static final String INSPECTIONS_DELETE = "inspections:delete";

    // ── Clients ───────────────────────────────────────────────────────────────
    public static final String CLIENTS_READ = "clients:read";
    public static final String CLIENTS_WRITE = "clients:write";
    public static final String CLIENTS_DELETE = "clients:delete";
    public static final String CLIENTS_STATISTICS = "clients:statistics";

    // ── Inquiries ─────────────────────────────────────────────────────────────
    public static final String INQUIRIES_READ = "inquiries:read";
    public static final String INQUIRIES_WRITE = "inquiries:write";
    public static final String INQUIRIES_ASSIGN = "inquiries:assign";
    public static final String INQUIRIES_CONVERT = "inquiries:convert";
    public static final String INQUIRIES_DELETE = "inquiries:delete";
    public static final String LEAD_SCORING_READ = "lead-scoring:read";

    // ── Reservations ──────────────────────────────────────────────────────────
    public static final String RESERVATIONS_READ = "reservations:read";
    public static final String RESERVATIONS_WRITE = "reservations:write";
    public static final String RESERVATIONS_CONVERT = "reservations:convert";
    public static final String RESERVATIONS_DEPOSIT = "reservations:deposit";

    // ── Sales ─────────────────────────────────────────────────────────────────
    public static final String SALES_READ = "sales:read";
    public static final String SALES_CREATE = "sales:create";
    public static final String SALES_UPDATE = "sales:update";
    public static final String SALES_DELETE = "sales:delete";
    public static final String SALES_TOTALS = "sales:totals";

    // ── Finance ───────────────────────────────────────────────────────────────
    public static final String TRANSACTIONS_READ = "transactions:read";
    public static final String TRANSACTIONS_CREATE = "transactions:create";
    public static final String TRANSACTIONS_UPDATE = "transactions:update";
    public static final String TRANSACTIONS_DELETE = "transactions:delete";

    // ── Employees ─────────────────────────────────────────────────────────────
    public static final String EMPLOYEES_LOOKUP = "employees:lookup";
    public static final String EMPLOYEES_READ = "employees:read";
    public static final String EMPLOYEES_WRITE = "employees:write";
    public static final String EMPLOYEES_DELETE = "employees:delete";

    // ── Tasks & events ────────────────────────────────────────────────────────
    public static final String TASKS_READ = "tasks:read";
    public static final String TASKS_WRITE = "tasks:write";
    public static final String TASKS_ASSIGN = "tasks:assign";
    public static final String TASKS_DELETE = "tasks:delete";
    public static final String TASKS_STATISTICS = "tasks:statistics";
    public static final String EVENTS_READ = "events:read";
    public static final String EVENTS_WRITE = "events:write";
    public static final String EVENTS_DELETE = "events:delete";

    // ── Files ─────────────────────────────────────────────────────────────────
    public static final String FILES_READ = "files:read";
    public static final String FILES_UPLOAD = "files:upload";
    public static final String FILES_ARCHIVE = "files:archive";
    public static final String FILES_DELETE = "files:delete";
    public static final String FILES_ADMIN = "files:admin";

    // ── Dashboards ────────────────────────────────────────────────────────────
    public static final String DASHBOARDS_ADMIN = "dashboards:admin";
    public static final String DASHBOARDS_SALES = "dashboards:sales";
    public static final String DASHBOARDS_INSPECTOR = "dashboards:inspector";
    public static final String DASHBOARDS_FINANCE = "dashboards:finance";
    public static final String DASHBOARDS_STORE_MANAGER = "dashboards:store-manager";

    // ── Notifications & audit ─────────────────────────────────────────────────
    public static final String NOTIFICATIONS_ADMIN = "notifications:admin";
    public static final String NOTIFICATION_TEMPLATES_READ = "notification-templates:read";
    public static final String NOTIFICATION_TEMPLATES_WRITE = "notification-templates:write";
    public static final String NOTIFICATION_TEMPLATES_DELETE = "notification-templates:delete";
    public static final String AUDIT_LOGS_READ = "audit-logs:read";

    // ── RBAC administration ───────────────────────────────────────────────────
    public static final String RBAC_READ = "rbac:read";
    public static final String RBAC_ROLES_ASSIGN = "rbac:roles:assign";
    public static final String RBAC_SCOPES_MANAGE = "rbac:scopes:manage";
    public static final String RBAC_ACL_MANAGE = "rbac:acl:manage";
    public static final String RBAC_ACL_PURGE = "rbac:acl:purge";
    public static final String RBAC_PERMISSIONS_GRANT = "rbac:permissions:grant";
}
