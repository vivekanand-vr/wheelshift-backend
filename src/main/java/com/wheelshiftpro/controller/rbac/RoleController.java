package com.wheelshiftpro.controller.rbac;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.rbac.RoleResponse;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.rbac.RoleService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Read-only view of the six fixed roles and their permissions. Roles and the permissions they carry are
 * defined in code ({@code RoleType}, {@code RolePermissions}); they cannot be created, edited or deleted.
 */
@RestController
@RequestMapping("/api/v1/rbac/roles")
@RequiredArgsConstructor
@Tag(name = "RBAC - Roles", description = "The fixed roles and the permissions each role carries")
public class RoleController {

    private final RoleService roleService;

    @GetMapping("/{roleId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get role by ID", description = "A role with the permissions it carries")
    public ResponseEntity<ApiResponse<RoleResponse>> getRoleById(@PathVariable Long roleId) {
        RoleResponse response = roleService.getRoleById(roleId);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/name/{name}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get role by name", description = "A role (SUPER_ADMIN, ADMIN, SALES, INSPECTOR, FINANCE, STORE_MANAGER) with its permissions")
    public ResponseEntity<ApiResponse<RoleResponse>> getRoleByName(@PathVariable RoleType name) {
        RoleResponse response = roleService.getRoleByName(name);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get all roles", description = "The six roles with the permissions each carries")
    public ResponseEntity<ApiResponse<List<RoleResponse>>> getAllRoles() {
        List<RoleResponse> response = roleService.getAllRoles();
        return ResponseEntity.ok(ApiResponse.success(response));
    }
}
