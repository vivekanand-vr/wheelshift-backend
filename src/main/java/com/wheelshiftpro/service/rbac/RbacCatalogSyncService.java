package com.wheelshiftpro.service.rbac;

import java.util.List;

/**
 * Writes the permission catalog ({@code PermissionCode}) and the role → permission matrix
 * ({@code RolePermissions}) to the {@code permissions}, {@code roles} and {@code role_permissions} tables,
 * so database listings show what the code enforces. Runs at application start; idempotent.
 */
public interface RbacCatalogSyncService {

    /**
     * Upserts every catalog permission, makes each role's permission rows equal to the matrix, and deletes
     * permission rows that are not in the catalog together with any custom grants of them (each one logged
     * and audited).
     */
    SyncReport synchronize();

    /** What a synchronisation changed; all empty/zero when the database was already in sync. */
    record SyncReport(List<String> createdPermissions,
                      List<String> updatedPermissions,
                      List<String> removedPermissions,
                      int removedCustomGrants,
                      List<String> createdRoles,
                      List<String> updatedRoles) {

        public boolean changedAnything() {
            return !createdPermissions.isEmpty() || !updatedPermissions.isEmpty() || !removedPermissions.isEmpty()
                    || removedCustomGrants > 0 || !createdRoles.isEmpty() || !updatedRoles.isEmpty();
        }
    }
}
