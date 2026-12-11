package com.wheelshiftpro.controller;

import org.springframework.validation.annotation.Validated;
import com.wheelshiftpro.validation.OnCreate;
import com.wheelshiftpro.dto.request.action.PasswordResetRequest;
import com.wheelshiftpro.dto.request.action.StatusUpdateRequest;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.dto.response.EmployeeLookupResponse;
import com.wheelshiftpro.dto.response.EmployeePerformanceResponse;
import com.wheelshiftpro.dto.request.EmployeeRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.EmployeeResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.service.EmployeeService;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/employees")
@RequiredArgsConstructor
@Tag(name = "Employee Management", description = "APIs for managing employees and staff")
public class EmployeeController {

    private final EmployeeService employeeService;

    @PostMapping
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_WRITE + "')")
    @Operation(summary = "Create a new employee", description = "Registers a new employee in the system")
    public ResponseEntity<ApiResponse<EmployeeResponse>> createEmployee(
            @Validated(OnCreate.class) @RequestBody EmployeeRequest request) {
        EmployeeResponse response = employeeService.createEmployee(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Employee created successfully", response));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_WRITE + "')")
    @Operation(summary = "Update an employee", description = "Updates an existing employee's profile by ID. "
            + "The password and the status are not changed here: use PUT /{id}/password and PUT /{id}/status "
            + "(409 PASSWORD_NOT_EDITABLE / STATUS_NOT_EDITABLE).")
    public ResponseEntity<ApiResponse<EmployeeResponse>> updateEmployee(
            @Parameter(description = "Employee ID") @PathVariable Long id,
            @Valid @RequestBody EmployeeRequest request) {
        EmployeeResponse response = employeeService.updateEmployee(id, request);
        return ResponseEntity.ok(ApiResponse.success("Employee updated successfully", response));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_LOOKUP + "')")
    @Operation(summary = "Get employee by ID", description = "Retrieves a specific employee by their ID")
    public ResponseEntity<ApiResponse<EmployeeResponse>> getEmployeeById(
            @Parameter(description = "Employee ID") @PathVariable Long id) {
        EmployeeResponse response = employeeService.getEmployeeById(id);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_READ + "')")
    @Operation(summary = "Get all employees", description = "Retrieves all employees with pagination and optional regex search")
    public ResponseEntity<ApiResponse<PageResponse<EmployeeResponse>>> getAllEmployees(
            @Parameter(description = "Search term (regex pattern) to filter employees by name, email, position, or department") @RequestParam(required = false) String search,
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<EmployeeResponse> response = employeeService.getAllEmployees(search, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_DELETE + "')")
    @Operation(summary = "Delete an employee", description = "Deletes an employee by ID")
    public ResponseEntity<ApiResponse<Void>> deleteEmployee(
            @Parameter(description = "Employee ID") @PathVariable Long id) {
        employeeService.deleteEmployee(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Employee deleted successfully", null));
    }

    @GetMapping("/search")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_READ + "')")
    @Operation(summary = "Search employees", description = "Search employees by name, role, or status")
    public ResponseEntity<ApiResponse<PageResponse<EmployeeResponse>>> searchEmployees(
            @Parameter(description = "Name or email filter (partial, case-insensitive)") @RequestParam(required = false) String name,
            @Parameter(description = "RBAC role filter") @RequestParam(required = false) RoleType role,
            @Parameter(description = "Employee status filter") @RequestParam(required = false) EmployeeStatus status,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<EmployeeResponse> response = employeeService.searchEmployees(name, role, status, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/role/{role}")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_READ + "')")
    @Operation(summary = "Get employees by role", description = "Employees holding the given RBAC role (not the free-text position)")
    public ResponseEntity<ApiResponse<PageResponse<EmployeeResponse>>> getEmployeesByRole(
            @Parameter(description = "RBAC role, e.g. SALES") @PathVariable RoleType role,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<EmployeeResponse> response = employeeService.getEmployeesByRole(role, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/lookup")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_LOOKUP + "')")
    @Operation(summary = "Employee picker lookup",
               description = "Lightweight list (id, name, position, status, roles) for assignment pickers. "
                       + "Available to any authenticated user; no contact details are returned.")
    public ResponseEntity<ApiResponse<PageResponse<EmployeeLookupResponse>>> lookupEmployees(
            @Parameter(description = "Case-insensitive match on name or email") @RequestParam(required = false) String q,
            @Parameter(description = "Role filter") @RequestParam(required = false) RoleType role,
            @Parameter(description = "Status filter (pickers usually pass ACTIVE)") @RequestParam(required = false) EmployeeStatus status,
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size (max 100)") @RequestParam(defaultValue = "20") int size) {
        PageResponse<EmployeeLookupResponse> response = employeeService.lookupEmployees(q, role, status, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/active")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_READ + "')")
    @Operation(summary = "Get active employees", description = "Retrieves all active employees")
    public ResponseEntity<ApiResponse<PageResponse<EmployeeResponse>>> getActiveEmployees(
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<EmployeeResponse> response = employeeService.getActiveEmployees(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_WRITE + "')")
    @Operation(summary = "Update employee status", description = "Updates the status of an employee")
    public ResponseEntity<ApiResponse<Void>> updateEmployeeStatus(
            @Parameter(description = "Employee ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) StatusUpdateRequest<EmployeeStatus> body,
            @Parameter(description = "Deprecated: send {\"status\": …} in the JSON body", deprecated = true) @RequestParam(required = false) EmployeeStatus status) {
        EmployeeStatus newStatus = ActionParams.require(body, StatusUpdateRequest::getStatus, status, "status");
        employeeService.updateEmployeeStatus(id, newStatus);
        return ResponseEntity.ok(ApiResponse.<Void>success("Employee status updated successfully", null));
    }

    @PutMapping("/{id}/password")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_WRITE + "')")
    @Operation(summary = "Reset an employee's password",
            description = "Administrator reset: sets a new password and signs the employee out everywhere. "
                    + "Audited CRITICAL. Your own password: PUT /auth/me/password.")
    public ResponseEntity<ApiResponse<Void>> resetEmployeePassword(
            @Parameter(description = "Employee ID") @PathVariable Long id,
            @Valid @RequestBody PasswordResetRequest request) {
        employeeService.resetPassword(id, request.getNewPassword());
        return ResponseEntity.ok(ApiResponse.<Void>success("Password reset successfully", null));
    }

    @GetMapping("/{id}/performance")
    @PreAuthorize("hasAuthority('" + Perm.EMPLOYEES_READ + "')")
    @Operation(summary = "Get employee performance", description = "Retrieves performance metrics for an employee")
    public ResponseEntity<ApiResponse<EmployeePerformanceResponse>> getEmployeePerformance(
            @Parameter(description = "Employee ID") @PathVariable Long id) {
        EmployeePerformanceResponse performance = employeeService.getEmployeePerformance(id);
        return ResponseEntity.ok(ApiResponse.success(performance));
    }
}
