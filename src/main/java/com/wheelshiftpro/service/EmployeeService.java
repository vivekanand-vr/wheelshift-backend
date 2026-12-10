package com.wheelshiftpro.service;

import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.dto.response.EmployeeLookupResponse;
import com.wheelshiftpro.dto.response.EmployeePerformanceResponse;
import com.wheelshiftpro.dto.request.EmployeeRequest;
import com.wheelshiftpro.dto.response.EmployeeResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.EmployeeStatus;
import java.util.Optional;

/**
 * Service interface for employee management operations.
 */
public interface EmployeeService {

    /**
     * Creates a new employee in the system.
     * Validates email uniqueness before creation.
     *
     * @param request the employee creation request
     * @return the created employee response
     * @throws com.wheelshiftpro.exception.DuplicateResourceException if email already exists
     */
    EmployeeResponse createEmployee(EmployeeRequest request);

    /**
     * Updates an existing employee.
     *
     * @param id the employee ID
     * @param request the update request
     * @return the updated employee response
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if employee not found
     */
    EmployeeResponse updateEmployee(Long id, EmployeeRequest request);

    /**
     * Retrieves an employee by ID.
     *
     * @param id the employee ID
     * @return the employee response
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if employee not found
     */
    EmployeeResponse getEmployeeById(Long id);

    /**
     * Retrieves all employees with pagination and optional regex search.
     *
     * @param search the search term (regex pattern) to filter employees (optional)
     * @param page the page number (0-indexed)
     * @param size the page size
     * @return paginated employee responses
     */
    PageResponse<EmployeeResponse> getAllEmployees(String search, int page, int size);

    /**
     * Deletes an employee by ID.
     * Prevents deletion if employee has associated sales, tasks, or events.
     *
     * @param id the employee ID
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if employee not found
     * @throws com.wheelshiftpro.exception.BusinessException if employee has dependencies
     */
    void deleteEmployee(Long id);

    /**
     * Searches employees by name, role, or status.
     *
     * @param name optional name filter (partial match)
     * @param role optional role filter
     * @param status optional status filter
     * @param page the page number
     * @param size the page size
     * @return paginated search results
     */
    PageResponse<EmployeeResponse> searchEmployees(String name, com.wheelshiftpro.enums.rbac.RoleType role, EmployeeStatus status, int page, int size);

    /**
     * Retrieves employees by role.
     *
     * @param role the role to filter by
     * @param page the page number
     * @param size the page size
     * @return paginated employees with the specified role
     */
    PageResponse<EmployeeResponse> getEmployeesByRole(com.wheelshiftpro.enums.rbac.RoleType role, int page, int size);

    /**
     * Retrieves active employees only.
     *
     * @param page the page number
     * @param size the page size
     * @return paginated active employees
     */
    PageResponse<EmployeeResponse> getActiveEmployees(int page, int size);

    /**
     * Lightweight picker lookup (id, name, position, status, roles) for any authenticated user.
     *
     * @param query  optional case-insensitive match on name or email
     * @param role   optional role filter
     * @param status optional status filter
     */
    PageResponse<EmployeeLookupResponse> lookupEmployees(String query, RoleType role, EmployeeStatus status, int page, int size);

    /**
     * Updates employee status.
     *
     * @param id the employee ID
     * @param status the new status
     * @return the updated employee response
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if employee not found
     */
    EmployeeResponse updateEmployeeStatus(Long id, EmployeeStatus status);

    /**
     * Retrieves employee performance metrics including total sales and commission.
     *
     * @param id the employee ID
     * @return performance statistics
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if employee not found
     */
    EmployeePerformanceResponse getEmployeePerformance(Long id);

    /**
     * Sales performance of one employee within an optional, inclusive date range.
     *
     * @param id        employee ID
     * @param startDate inclusive start; null = from the beginning
     * @param endDate   inclusive end; null = up to now
     */
    EmployeePerformanceResponse getEmployeePerformance(Long id, java.time.LocalDate startDate, java.time.LocalDate endDate);

    /**
     * Finds an employee entity by email address.
     * Used internally for authentication flows.
     *
     * @param email the employee's email
     * @return the Employee entity, or empty if not found
     */
    Optional<Employee> findByEmail(String email);

    /**
     * Sets a new password for another employee (administrator reset). Revokes the employee's tokens and writes a
     * CRITICAL {@code PASSWORD_RESET} audit entry. Employees change their own password with
     * {@code PUT /auth/me/password} (409 {@code SELF_PASSWORD_RESET_FORBIDDEN} here).
     */
    void resetPassword(Long id, String newPassword);
}
