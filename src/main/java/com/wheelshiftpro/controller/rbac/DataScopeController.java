package com.wheelshiftpro.controller.rbac;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.request.rbac.DataScopeRequest;
import com.wheelshiftpro.dto.response.rbac.DataScopeResponse;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.rbac.DataScopeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

/**
 * Controller for managing employee data scopes
 */
@RestController
@RequestMapping("/api/v1/rbac/employees")
@RequiredArgsConstructor
@Tag(name = "RBAC - Data Scopes", description = "Employee data scope management endpoints")
public class DataScopeController {

    private final DataScopeService dataScopeService;

    @GetMapping("/{employeeId}/scopes")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get employee scopes", description = "Retrieve all data scopes for an employee")
    public ResponseEntity<ApiResponse<Set<DataScopeResponse>>> getEmployeeScopes(@PathVariable Long employeeId) {
        Set<DataScopeResponse> response = dataScopeService.getScopesByEmployeeId(employeeId);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/scopes/{scopeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get scope by ID", description = "Retrieve a specific data scope by ID")
    public ResponseEntity<ApiResponse<DataScopeResponse>> getScopeById(@PathVariable Long scopeId) {
        DataScopeResponse response = dataScopeService.getScopeById(scopeId);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/{employeeId}/scopes")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_SCOPES_MANAGE + "')")
    @Operation(summary = "Add scope to employee", description = "Add a data scope to an employee. LOCATION value = storage-location id, DEPARTMENT = department name, ASSIGNMENT = OWN. Not your own scopes; a SUPER_ADMIN's only as SUPER_ADMIN.")
    public ResponseEntity<ApiResponse<DataScopeResponse>> addScopeToEmployee(
            @PathVariable Long employeeId,
            @Valid @RequestBody DataScopeRequest request) {
        DataScopeResponse response = dataScopeService.addScopeToEmployee(employeeId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }

    @PutMapping("/scopes/{scopeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_SCOPES_MANAGE + "')")
    @Operation(summary = "Update a scope", description = "Change the effect and description of a scope (type and value cannot change)")
    public ResponseEntity<ApiResponse<DataScopeResponse>> updateScope(
            @PathVariable Long scopeId,
            @Valid @RequestBody DataScopeRequest request) {
        DataScopeResponse response = dataScopeService.updateScope(scopeId, request);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @DeleteMapping("/scopes/{scopeId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_SCOPES_MANAGE + "')")
    @Operation(summary = "Remove scope", description = "Remove a data scope from an employee")
    public ResponseEntity<ApiResponse<Void>> removeScope(@PathVariable Long scopeId) {
        dataScopeService.removeScopeFromEmployee(scopeId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }
}
