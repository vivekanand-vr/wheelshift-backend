package com.wheelshiftpro.service;

import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;

/**
 * Record-level (ACL) checks behind {@code @recordAccess} in {@code @PreAuthorize} expressions.
 *
 * <p>Endpoint access is decided by permissions ({@code hasAuthority('cars:write')}, see
 * {@code RolePermissions}); data scopes by {@code DataScopeFilter}. This service only answers
 * "does this employee have an ACL grant of at least this level on this record".
 */
public interface AuthorizationService {

    /** SUPER_ADMIN holds the role. */
    boolean isSuperAdmin(Long employeeId);

    /**
     * SUPER_ADMIN → true; otherwise an ACL grant for the employee, or one of their roles, with access at
     * least {@code minAccess} on the record.
     */
    boolean hasResourceAccess(Long employeeId, ResourceType resourceType, Long resourceId, AccessLevel minAccess);
}
