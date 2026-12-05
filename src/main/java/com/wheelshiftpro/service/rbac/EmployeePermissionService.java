package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.dto.request.rbac.EmployeePermissionRequest;
import com.wheelshiftpro.dto.response.rbac.EmployeePermissionResponse;

import java.util.List;
import java.util.Set;

/**
 * Custom grants: catalog permissions given to one employee on top of their roles. They become Spring
 * authorities on the employee's next request, so they open exactly the endpoints gated on that permission.
 * Writes are guarded by {@link RbacAdministrationGuard} and audited at CRITICAL level.
 */
public interface EmployeePermissionService {

    /**
     * 404 employee; 422 {@code UNKNOWN_PERMISSION}; 403 {@code SELF_MODIFICATION_FORBIDDEN},
     * {@code SUPER_ADMIN_PROTECTED}, {@code RBAC_PERMISSION_GRANT_FORBIDDEN}, {@code PERMISSION_NOT_HELD};
     * 409 when already granted. The granting employee is the authenticated one.
     */
    EmployeePermissionResponse assignPermissionToEmployee(Long employeeId, EmployeePermissionRequest request);

    /**
     * @param permission the permission code ({@code clients:read}) or its row id
     */
    void removePermissionFromEmployee(Long employeeId, String permission);

    List<EmployeePermissionResponse> getEmployeeCustomPermissions(Long employeeId);

    Set<String> getEmployeeCustomPermissionNames(Long employeeId);

    void removeAllCustomPermissions(Long employeeId);

    EmployeePermissionResponse getEmployeePermissionById(Long id);
}
