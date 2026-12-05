package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.dto.response.rbac.RoleResponse;
import com.wheelshiftpro.enums.rbac.RoleType;

import java.util.List;
import java.util.Set;

/**
 * Roles are the six fixed {@link RoleType}s with the permissions of
 * {@link com.wheelshiftpro.security.RolePermissions}; they cannot be created, edited or deleted.
 * What can change is which employee holds which role, under the rules of {@link RbacAdministrationGuard}.
 */
public interface RoleService {

    RoleResponse getRoleById(Long roleId);

    RoleResponse getRoleByName(RoleType name);

    List<RoleResponse> getAllRoles();

    Set<RoleResponse> getRolesByEmployeeId(Long employeeId);

    /**
     * Assigns a role. 403 {@code SELF_MODIFICATION_FORBIDDEN}, {@code SUPER_ADMIN_PROTECTED},
     * {@code PRIVILEGED_ROLE_FORBIDDEN}; 409 {@code ROLE_ALREADY_ASSIGNED}.
     */
    void assignRoleToEmployee(Long employeeId, Long roleId);

    /**
     * Removes a role. Same 403 codes as assigning; 409 {@code ROLE_NOT_ASSIGNED}, {@code LAST_SUPER_ADMIN}.
     */
    void removeRoleFromEmployee(Long employeeId, Long roleId);
}
