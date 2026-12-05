package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.dto.response.rbac.PermissionResponse;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read access to the permission catalog ({@link PermissionCode}) and the role → permission matrix
 * ({@link com.wheelshiftpro.security.RolePermissions}). Both are fixed in code: permissions cannot be
 * created, changed or deleted at runtime. Lists come back in catalog order.
 */
public interface PermissionService {

    /** The whole catalog, with database ids. */
    List<PermissionResponse> getAllPermissions();

    /** 404 when the id is not a catalog permission. */
    PermissionResponse getPermissionById(Long permissionId);

    /** 404 when the code is not in the catalog. */
    PermissionResponse getPermissionByName(String name);

    /** The permissions the matrix gives the role with this id. */
    List<PermissionResponse> getPermissionsByRoleId(Long roleId);

    /** Effective permissions of an employee: their roles' permissions plus their custom grants. */
    List<PermissionResponse> getPermissionsByEmployeeId(Long employeeId);

    /** Effective permission codes of an employee (what {@code /auth/me} returns), sorted. */
    Set<String> getEmployeePermissions(Long employeeId);

    /** Role → permission codes (catalog order) for all six roles. */
    Map<RoleType, List<String>> getRolePermissionMatrix();

    /** Describes catalog entries, in catalog order, with their database ids. */
    List<PermissionResponse> describe(Collection<PermissionCode> codes);

    /**
     * @return the catalog entry for {@code code}
     * @throws com.wheelshiftpro.exception.InvalidRequestException 422 {@code UNKNOWN_PERMISSION} otherwise
     */
    PermissionCode requireCatalogPermission(String code);
}
