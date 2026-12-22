package com.wheelshiftpro.enums.rbac;

import com.wheelshiftpro.security.Perm;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The permission catalog: every {@code resource:action} the application checks, with a description.
 *
 * <p>This enum is the source of truth. Permissions cannot be created through the API; the startup
 * synchroniser ({@code RbacCatalogSyncServiceImpl}) upserts these rows into {@code permissions} and removes
 * rows that are not listed here. Which roles hold which permission is defined in
 * {@link com.wheelshiftpro.security.RolePermissions}.
 */
public enum PermissionCode {

    // ── Vehicles
    CARS_READ(Perm.CARS_READ, "Vehicles", "View cars, their movement history and similar-car recommendations"),
    CARS_WRITE(Perm.CARS_WRITE, "Vehicles", "Create and update cars, move them between locations, change their status"),
    CARS_DELETE(Perm.CARS_DELETE, "Vehicles", "Delete cars"),
    MOTORCYCLES_READ(Perm.MOTORCYCLES_READ, "Vehicles", "View motorcycles, their movement history and similar-motorcycle recommendations"),
    MOTORCYCLES_WRITE(Perm.MOTORCYCLES_WRITE, "Vehicles", "Create and update motorcycles, move them, change their status, VIN/registration checks"),
    MOTORCYCLES_DELETE(Perm.MOTORCYCLES_DELETE, "Vehicles", "Delete motorcycles"),
    INVENTORY_STATISTICS(Perm.INVENTORY_STATISTICS, "Vehicles", "Car inventory statistics, motorcycle counts by status and average selling price"),
    INVENTORY_VALUE(Perm.INVENTORY_VALUE, "Vehicles", "Vehicle purchase price and profit, total inventory value of cars and motorcycles"),
    VEHICLE_MODELS_READ(Perm.VEHICLE_MODELS_READ, "Vehicles", "View car and motorcycle models (makes, variants, fuel/body types)"),
    VEHICLE_MODELS_WRITE(Perm.VEHICLE_MODELS_WRITE, "Vehicles", "Create and update car and motorcycle models"),
    VEHICLE_MODELS_DELETE(Perm.VEHICLE_MODELS_DELETE, "Vehicles", "Delete car and motorcycle models"),
    // ── Storage
    STORAGE_READ(Perm.STORAGE_READ, "Storage", "View storage locations, their vehicles and capacity"),
    STORAGE_CREATE(Perm.STORAGE_CREATE, "Storage", "Create storage locations"),
    STORAGE_UPDATE(Perm.STORAGE_UPDATE, "Storage", "Update storage locations"),
    STORAGE_DELETE(Perm.STORAGE_DELETE, "Storage", "Delete storage locations"),
    // ── Inspections
    INSPECTIONS_READ(Perm.INSPECTIONS_READ, "Inspections", "View car and motorcycle inspections"),
    INSPECTIONS_CREATE(Perm.INSPECTIONS_CREATE, "Inspections", "Record car and motorcycle inspections"),
    INSPECTIONS_UPDATE(Perm.INSPECTIONS_UPDATE, "Inspections", "Update inspections"),
    INSPECTIONS_DELETE(Perm.INSPECTIONS_DELETE, "Inspections", "Delete inspections"),
    // ── Clients
    CLIENTS_READ(Perm.CLIENTS_READ, "Clients", "View, search and look up clients, top buyers"),
    CLIENTS_WRITE(Perm.CLIENTS_WRITE, "Clients", "Create and update clients, change client status"),
    CLIENTS_DELETE(Perm.CLIENTS_DELETE, "Clients", "Delete clients"),
    CLIENTS_STATISTICS(Perm.CLIENTS_STATISTICS, "Clients", "Client statistics"),
    // ── Inquiries
    INQUIRIES_READ(Perm.INQUIRIES_READ, "Inquiries", "View and search inquiries, inquiry statistics"),
    INQUIRIES_WRITE(Perm.INQUIRIES_WRITE, "Inquiries", "Create and update inquiries, change inquiry status"),
    INQUIRIES_ASSIGN(Perm.INQUIRIES_ASSIGN, "Inquiries", "Assign inquiries to employees"),
    INQUIRIES_CONVERT(Perm.INQUIRIES_CONVERT, "Inquiries", "Convert inquiries into reservations"),
    INQUIRIES_DELETE(Perm.INQUIRIES_DELETE, "Inquiries", "Delete inquiries"),
    LEAD_SCORING_READ(Perm.LEAD_SCORING_READ, "Inquiries", "Score inquiries (AI lead scoring)"),
    // ── Reservations
    RESERVATIONS_READ(Perm.RESERVATIONS_READ, "Reservations", "View reservations"),
    RESERVATIONS_WRITE(Perm.RESERVATIONS_WRITE, "Reservations", "Create, update and cancel reservations"),
    RESERVATIONS_CONVERT(Perm.RESERVATIONS_CONVERT, "Reservations", "Convert reservations into sales"),
    RESERVATIONS_DEPOSIT(Perm.RESERVATIONS_DEPOSIT, "Reservations", "Mark reservation deposits paid or unpaid"),
    // ── Sales
    SALES_READ(Perm.SALES_READ, "Sales", "View sales and sales performance"),
    SALES_CREATE(Perm.SALES_CREATE, "Sales", "Record sales"),
    SALES_UPDATE(Perm.SALES_UPDATE, "Sales", "Update sales"),
    SALES_DELETE(Perm.SALES_DELETE, "Sales", "Delete sales (with their ledger row)"),
    SALES_TOTALS(Perm.SALES_TOTALS, "Sales", "Total revenue and commission"),
    // ── Finance
    TRANSACTIONS_READ(Perm.TRANSACTIONS_READ, "Finance", "View and search financial transactions, totals and the financial summary"),
    TRANSACTIONS_CREATE(Perm.TRANSACTIONS_CREATE, "Finance", "Record financial transactions"),
    TRANSACTIONS_UPDATE(Perm.TRANSACTIONS_UPDATE, "Finance", "Update financial transactions"),
    TRANSACTIONS_DELETE(Perm.TRANSACTIONS_DELETE, "Finance", "Delete financial transactions"),
    // ── Employees
    EMPLOYEES_LOOKUP(Perm.EMPLOYEES_LOOKUP, "Employees", "Look up colleagues (picker) and open an employee profile"),
    EMPLOYEES_READ(Perm.EMPLOYEES_READ, "Employees", "List and search the employee directory, employees by role, performance"),
    EMPLOYEES_WRITE(Perm.EMPLOYEES_WRITE, "Employees", "Create and update employees, change employee status"),
    EMPLOYEES_DELETE(Perm.EMPLOYEES_DELETE, "Employees", "Delete employees"),
    // ── Tasks & events
    TASKS_READ(Perm.TASKS_READ, "Tasks & events", "View tasks and the task board"),
    TASKS_WRITE(Perm.TASKS_WRITE, "Tasks & events", "Create and update tasks, change task status"),
    TASKS_ASSIGN(Perm.TASKS_ASSIGN, "Tasks & events", "Assign tasks to employees"),
    TASKS_DELETE(Perm.TASKS_DELETE, "Tasks & events", "Delete tasks"),
    TASKS_STATISTICS(Perm.TASKS_STATISTICS, "Tasks & events", "Task statistics"),
    EVENTS_READ(Perm.EVENTS_READ, "Tasks & events", "View calendar events"),
    EVENTS_WRITE(Perm.EVENTS_WRITE, "Tasks & events", "Create and update events"),
    EVENTS_DELETE(Perm.EVENTS_DELETE, "Tasks & events", "Delete events"),
    // ── Files
    FILES_READ(Perm.FILES_READ, "Files", "Download files and read file metadata"),
    FILES_UPLOAD(Perm.FILES_UPLOAD, "Files", "Upload files"),
    FILES_ARCHIVE(Perm.FILES_ARCHIVE, "Files", "Archive and restore files"),
    FILES_DELETE(Perm.FILES_DELETE, "Files", "Soft- and hard-delete files"),
    FILES_ADMIN(Perm.FILES_ADMIN, "Files", "Storage statistics and clean-up of deleted files"),
    // ── Dashboards
    DASHBOARDS_ADMIN(Perm.DASHBOARDS_ADMIN, "Dashboards", "Admin dashboard"),
    DASHBOARDS_SALES(Perm.DASHBOARDS_SALES, "Dashboards", "Sales dashboard"),
    DASHBOARDS_INSPECTOR(Perm.DASHBOARDS_INSPECTOR, "Dashboards", "Inspector dashboard"),
    DASHBOARDS_FINANCE(Perm.DASHBOARDS_FINANCE, "Dashboards", "Finance dashboard"),
    DASHBOARDS_STORE_MANAGER(Perm.DASHBOARDS_STORE_MANAGER, "Dashboards", "Store manager dashboard"),
    // ── Notifications & audit
    NOTIFICATIONS_ADMIN(Perm.NOTIFICATIONS_ADMIN, "Notifications & audit", "Send notification events and jobs, read anyone's notifications and preferences"),
    NOTIFICATION_TEMPLATES_READ(Perm.NOTIFICATION_TEMPLATES_READ, "Notifications & audit", "View notification templates"),
    NOTIFICATION_TEMPLATES_WRITE(Perm.NOTIFICATION_TEMPLATES_WRITE, "Notifications & audit", "Create and update notification templates"),
    NOTIFICATION_TEMPLATES_DELETE(Perm.NOTIFICATION_TEMPLATES_DELETE, "Notifications & audit", "Delete notification templates"),
    AUDIT_LOGS_READ(Perm.AUDIT_LOGS_READ, "Notifications & audit", "Read the audit log"),
    // ── RBAC administration
    RBAC_READ(Perm.RBAC_READ, "RBAC administration", "View roles, the permission catalog and matrix, employees' roles, custom permissions, data scopes and ACLs"),
    RBAC_ROLES_ASSIGN(Perm.RBAC_ROLES_ASSIGN, "RBAC administration", "Assign and remove roles (SUPER_ADMIN and ADMIN roles: SUPER_ADMIN only)"),
    RBAC_SCOPES_MANAGE(Perm.RBAC_SCOPES_MANAGE, "RBAC administration", "Add, change and remove employee data scopes"),
    RBAC_ACL_MANAGE(Perm.RBAC_ACL_MANAGE, "RBAC administration", "Add and remove record-level ACL grants"),
    RBAC_ACL_PURGE(Perm.RBAC_ACL_PURGE, "RBAC administration", "Remove every ACL grant of a record at once"),
    RBAC_PERMISSIONS_GRANT(Perm.RBAC_PERMISSIONS_GRANT, "RBAC administration", "Grant and revoke custom (per-employee) permissions");

    private static final Map<String, PermissionCode> BY_CODE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(PermissionCode::code, Function.identity()));

    private final String code;
    private final String group;
    private final String description;

    PermissionCode(String code, String group, String description) {
        this.code = code;
        this.group = group;
        this.description = description;
    }

    /** @return the authority string, e.g. {@code cars:write} */
    public String code() {
        return code;
    }

    /** @return the module the permission belongs to (for listings and docs) */
    public String group() {
        return group;
    }

    public String description() {
        return description;
    }

    /** @return everything before the last {@code :} — {@code cars}, {@code rbac:roles} */
    public String resource() {
        return code.substring(0, code.lastIndexOf(':'));
    }

    /** @return everything after the last {@code :} — {@code write}, {@code assign} */
    public String action() {
        return code.substring(code.lastIndexOf(':') + 1);
    }

    /** @return true for the RBAC administration permissions ({@code rbac:*}), which only SUPER_ADMIN may grant */
    public boolean isRbacAdministration() {
        return code.startsWith("rbac:");
    }

    /** @return the catalog entry for {@code code}, or empty when the code is not in the catalog */
    public static Optional<PermissionCode> fromCode(String code) {
        return Optional.ofNullable(code == null ? null : BY_CODE.get(code.trim()));
    }
}
