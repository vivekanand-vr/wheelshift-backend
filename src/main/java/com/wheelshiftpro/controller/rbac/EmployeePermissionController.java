package com.wheelshiftpro.controller.rbac;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.request.rbac.EmployeePermissionRequest;
import com.wheelshiftpro.dto.response.rbac.EmployeePermissionResponse;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.rbac.EmployeePermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

/**
 * Custom grants: catalog permissions given to one employee on top of their roles. A grant takes effect on
 * the employee's next request. Granting needs {@code rbac:permissions:grant} (SUPER_ADMIN by default) and
 * is subject to the rules in {@code RbacAdministrationGuard}.
 */
@RestController
@RequestMapping("/api/v1/rbac/employee-permissions")
@RequiredArgsConstructor
@Tag(name = "Employee Custom Permissions", description = "Grant catalog permissions to individual employees")
public class EmployeePermissionController {

    private final EmployeePermissionService employeePermissionService;

    @PostMapping("/employees/{employeeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_PERMISSIONS_GRANT + "')")
    @Operation(summary = "Grant a custom permission",
               description = "Body {\"permission\": \"clients:read\", \"reason\": \"...\"}. Unknown codes → 422 UNKNOWN_PERMISSION; "
                       + "not to yourself; rbac:* permissions only by SUPER_ADMIN; others only permissions they hold")
    public ResponseEntity<ApiResponse<EmployeePermissionResponse>> assignPermissionToEmployee(
            @Parameter(description = "Employee ID") @PathVariable Long employeeId,
            @Valid @RequestBody EmployeePermissionRequest request) {
        EmployeePermissionResponse response = employeePermissionService.assignPermissionToEmployee(employeeId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }

    @DeleteMapping("/employees/{employeeId}/permissions/{permission}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_PERMISSIONS_GRANT + "')")
    @Operation(summary = "Revoke a custom permission",
               description = "The permission is given by code (clients:read) or by its row id")
    public ResponseEntity<ApiResponse<Void>> removePermissionFromEmployee(
            @Parameter(description = "Employee ID") @PathVariable Long employeeId,
            @Parameter(description = "Permission code or ID") @PathVariable String permission) {
        employeePermissionService.removePermissionFromEmployee(employeeId, permission);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }

    @GetMapping("/employees/{employeeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get employee's custom permissions",
               description = "All custom grants of an employee, with who granted them and why")
    public ResponseEntity<ApiResponse<List<EmployeePermissionResponse>>> getEmployeeCustomPermissions(
            @Parameter(description = "Employee ID") @PathVariable Long employeeId) {
        return ResponseEntity.ok(ApiResponse.success(employeePermissionService.getEmployeeCustomPermissions(employeeId)));
    }

    @GetMapping("/employees/{employeeId}/permission-names")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get employee's custom permission codes",
               description = "Custom permission codes (e.g. 'clients:read') of an employee")
    public ResponseEntity<ApiResponse<Set<String>>> getEmployeeCustomPermissionNames(
            @Parameter(description = "Employee ID") @PathVariable Long employeeId) {
        return ResponseEntity.ok(ApiResponse.success(employeePermissionService.getEmployeeCustomPermissionNames(employeeId)));
    }

    @DeleteMapping("/employees/{employeeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_PERMISSIONS_GRANT + "')")
    @Operation(summary = "Revoke all custom permissions of an employee",
               description = "Removes every custom grant of the employee (same rules as revoking one)")
    public ResponseEntity<ApiResponse<Void>> removeAllCustomPermissions(
            @Parameter(description = "Employee ID") @PathVariable Long employeeId) {
        employeePermissionService.removeAllCustomPermissions(employeeId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get a custom grant by ID", description = "One custom grant by its id")
    public ResponseEntity<ApiResponse<EmployeePermissionResponse>> getEmployeePermissionById(
            @Parameter(description = "Employee Permission ID") @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(employeePermissionService.getEmployeePermissionById(id)));
    }
}
