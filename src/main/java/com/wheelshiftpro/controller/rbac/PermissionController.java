package com.wheelshiftpro.controller.rbac;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.rbac.PermissionResponse;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.rbac.PermissionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Read-only view of the permission catalog and the role → permission matrix. Both are defined in code
 * ({@code PermissionCode}, {@code RolePermissions}); permissions cannot be created, edited or deleted.
 */
@RestController
@RequestMapping("/api/v1/rbac/permissions")
@RequiredArgsConstructor
@Tag(name = "RBAC - Permissions", description = "The permission catalog and the role → permission matrix")
public class PermissionController {

    private final PermissionService permissionService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Permission catalog", description = "Every permission the application checks, in catalog order")
    public ResponseEntity<ApiResponse<List<PermissionResponse>>> getAllPermissions() {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getAllPermissions()));
    }

    @GetMapping("/matrix")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Role → permission matrix", description = "For each role, the permission codes it carries")
    public ResponseEntity<ApiResponse<Map<RoleType, List<String>>>> getRolePermissionMatrix() {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getRolePermissionMatrix()));
    }

    @GetMapping("/{permissionId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get permission by ID", description = "A catalog permission by its row id")
    public ResponseEntity<ApiResponse<PermissionResponse>> getPermissionById(@PathVariable Long permissionId) {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getPermissionById(permissionId)));
    }

    @GetMapping("/name/{name}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get permission by code", description = "A catalog permission by its code (resource:action)")
    public ResponseEntity<ApiResponse<PermissionResponse>> getPermissionByName(@PathVariable String name) {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getPermissionByName(name)));
    }

    @GetMapping("/role/{roleId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get permissions by role", description = "The permissions a role carries")
    public ResponseEntity<ApiResponse<List<PermissionResponse>>> getPermissionsByRoleId(@PathVariable Long roleId) {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getPermissionsByRoleId(roleId)));
    }

    @GetMapping("/employee/{employeeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get effective permissions of an employee",
               description = "The permissions of the employee's roles plus their custom grants")
    public ResponseEntity<ApiResponse<List<PermissionResponse>>> getPermissionsByEmployeeId(@PathVariable Long employeeId) {
        return ResponseEntity.ok(ApiResponse.success(permissionService.getPermissionsByEmployeeId(employeeId)));
    }
}
