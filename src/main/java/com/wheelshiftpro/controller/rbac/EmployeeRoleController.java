package com.wheelshiftpro.controller.rbac;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.rbac.RoleResponse;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.rbac.RoleService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

/**
 * Controller for managing employee role assignments
 */
@RestController
@RequestMapping("/api/v1/rbac/employees")
@RequiredArgsConstructor
@Tag(name = "RBAC - Employee Roles", description = "Employee role assignment endpoints")
public class EmployeeRoleController {

    private final RoleService roleService;

    @GetMapping("/{employeeId}/roles")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get employee roles", description = "Retrieve all roles assigned to an employee")
    public ResponseEntity<ApiResponse<Set<RoleResponse>>> getEmployeeRoles(@PathVariable Long employeeId) {
        Set<RoleResponse> response = roleService.getRolesByEmployeeId(employeeId);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/{employeeId}/roles/{roleId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_ROLES_ASSIGN + "')")
    @Operation(summary = "Assign role to employee", description = "Assign a role to an employee. Not to yourself; SUPER_ADMIN and ADMIN roles, and any role of a SUPER_ADMIN, only as SUPER_ADMIN.")
    public ResponseEntity<ApiResponse<Void>> assignRoleToEmployee(
            @PathVariable Long employeeId,
            @PathVariable Long roleId) {
        roleService.assignRoleToEmployee(employeeId, roleId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Updated successfully", null));
    }

    @DeleteMapping("/{employeeId}/roles/{roleId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_ROLES_ASSIGN + "')")
    @Operation(summary = "Remove role from employee", description = "Remove a role from an employee (same rules as assigning; the last SUPER_ADMIN keeps the role)")
    public ResponseEntity<ApiResponse<Void>> removeRoleFromEmployee(
            @PathVariable Long employeeId,
            @PathVariable Long roleId) {
        roleService.removeRoleFromEmployee(employeeId, roleId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }
}
