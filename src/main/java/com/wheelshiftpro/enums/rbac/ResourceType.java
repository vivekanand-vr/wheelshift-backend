package com.wheelshiftpro.enums.rbac;

/**
 * Enum representing resource types for ACL (Access Control List).
 */
public enum ResourceType {
    CAR("cars"),
    CLIENT("clients"),
    INQUIRY("inquiries"),
    RESERVATION("reservations"),
    SALE("sales"),
    TRANSACTION("transactions");

    private final String permissionResource;

    ResourceType(String permissionResource) {
        this.permissionResource = permissionResource;
    }

    /**
     * The resource part of the seeded permission names ({@code cars:read}, {@code inquiries:write}, …).
     * Seeded names are plural and do not always follow the enum name (INQUIRY → inquiries).
     */
    public String permissionResource() {
        return permissionResource;
    }

    /**
     * @return the permission name for an action on this resource, e.g. {@code cars:write}
     */
    public String permission(String action) {
        return permissionResource + ":" + action;
    }
}
