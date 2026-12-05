package com.wheelshiftpro.dto.request.rbac;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Grants a catalog permission to one employee (a custom grant). Give the permission code
 * ({@code "permission": "clients:read"}); {@code permissionId} (the row id from {@code GET /rbac/permissions})
 * is still accepted. A code that is not in the catalog is rejected with 422 {@code UNKNOWN_PERMISSION}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmployeePermissionRequest {

    /** Permission code, e.g. {@code clients:read} */
    @Size(max = 96, message = "Permission must not exceed 96 characters")
    private String permission;

    /** Alternative to {@link #permission}: the permission's row id */
    private Long permissionId;

    /** Reason for granting this custom permission */
    @Size(max = 255, message = "Reason must not exceed 255 characters")
    private String reason;
}
