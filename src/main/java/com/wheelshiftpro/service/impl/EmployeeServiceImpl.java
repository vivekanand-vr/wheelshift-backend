package com.wheelshiftpro.service.impl;

import java.util.stream.Collectors;
import java.util.TreeSet;
import org.springframework.util.StringUtils;
import com.wheelshiftpro.dto.response.EmployeeLookupResponse;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.math.RoundingMode;
import com.wheelshiftpro.dto.response.EmployeePerformanceResponse;
import com.wheelshiftpro.dto.request.EmployeeRequest;
import com.wheelshiftpro.dto.response.EmployeeResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.EmployeeMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.EmployeeService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import com.wheelshiftpro.service.rbac.DepartmentScope;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class EmployeeServiceImpl implements EmployeeService {

    /** Bounds used when a performance date range is open-ended (within MySQL DATETIME range). */
    private static final LocalDateTime PERFORMANCE_RANGE_MIN = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final LocalDateTime PERFORMANCE_RANGE_MAX = LocalDateTime.of(9999, 12, 31, 0, 0);

    private final EmployeeRepository employeeRepository;
    private final SaleRepository saleRepository;
    private final EmployeeMapper employeeMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;
    private final com.wheelshiftpro.service.PasswordResetService passwordResetService;

    @Override
    public EmployeeResponse createEmployee(EmployeeRequest request) {
        log.debug("Creating employee: {}", request.getName());

        if (employeeRepository.existsByEmail(request.getEmail())) {
            throw new DuplicateResourceException("Employee", "email", request.getEmail());
        }

        Employee employee = employeeMapper.toEntity(request);

        // A given password is hashed; without one the employee is invited to set their own (issue 025). Until
        // then the stored hash is of a random secret nobody knows, so the account cannot be logged into.
        boolean invite = request.getPassword() == null || request.getPassword().isEmpty();
        employee.setPasswordHash(passwordEncoder.encode(invite
                ? java.util.UUID.randomUUID() + "-" + java.util.UUID.randomUUID()
                : request.getPassword()));

        Employee saved = employeeRepository.save(employee);
        if (invite) {
            passwordResetService.sendInvitation(saved);
        }

        auditService.log(AuditCategory.EMPLOYEE, saved.getId(), "CREATE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(), "Email: " + saved.getEmail());
        log.info("Created employee with ID: {}", saved.getId());
        return employeeMapper.toResponse(saved);
    }

    @Override
    public EmployeeResponse updateEmployee(Long id, EmployeeRequest request) {
        log.debug("Updating employee ID: {}", id);

        Employee employee = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", id));
        assertInScope(employee);
        assertMayManageAccount(employee);

        if (request.getEmail() != null &&
                employeeRepository.existsByEmailAndIdNot(request.getEmail(), id)) {
            throw new DuplicateResourceException("Employee", "email", request.getEmail());
        }

        // The password and the status have their own endpoints (checks, audit, token revocation)
        if (request.getPassword() != null && !request.getPassword().isEmpty()) {
            throw new BusinessException("The password cannot be changed here; use PUT /employees/{id}/password",
                    "PASSWORD_NOT_EDITABLE");
        }
        if (request.getStatus() != null && request.getStatus() != employee.getStatus()) {
            throw new BusinessException("The status cannot be changed here; use PUT /employees/{id}/status",
                    "STATUS_NOT_EDITABLE");
        }

        employeeMapper.updateEntityFromRequest(request, employee);

        Employee updated = employeeRepository.save(employee);

        auditService.log(AuditCategory.EMPLOYEE, id, "UPDATE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(), "Email: " + updated.getEmail());
        log.info("Updated employee ID: {}", id);
        return employeeMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public EmployeeResponse getEmployeeById(Long id) {
        log.debug("Fetching employee ID: {}", id);

        Employee employee = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", id));
        assertInScope(employee);

        return employeeMapper.toResponse(employee);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EmployeeResponse> getAllEmployees(String search, int page, int size) {
        log.debug("Fetching all employees - search: {}, page: {}, size: {}", search, page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<Employee> employeesPage;
        
        if (search != null && !search.trim().isEmpty()) {
            employeesPage = inScope(p -> employeeRepository.searchEmployeesByPattern(search, p), pageable);
        } else {
            employeesPage = inScope(employeeRepository::findAll, pageable);
        }

        return buildPageResponse(employeesPage);
    }

    @Override
    public void deleteEmployee(Long id) {
        log.debug("Deleting employee ID: {}", id);

        Employee employee = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", id));
        assertInScope(employee);
        assertMayManageAccount(employee);

        // Check if employee has associated sales
        if (!employee.getHandledSales().isEmpty()) {
            throw new BusinessException("Cannot delete employee with associated sales", "EMPLOYEE_HAS_SALES");
        }

        if (!employee.getAssignedTasks().isEmpty()) {
            throw new BusinessException("Cannot delete employee with assigned tasks", "EMPLOYEE_HAS_TASKS");
        }

        boolean isSuperAdmin = employee.getRoles().stream()
                .anyMatch(r -> r.getName() == RoleType.SUPER_ADMIN);
        if (isSuperAdmin && employeeRepository.countByRolesName(RoleType.SUPER_ADMIN) <= 1) {
            throw new BusinessException(
                    "Cannot delete the last SUPER_ADMIN account", "LAST_SUPER_ADMIN");
        }

        employeeRepository.delete(employee);
        auditService.log(AuditCategory.EMPLOYEE, id, "DELETE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(), "Email: " + employee.getEmail());
        log.info("Deleted employee ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EmployeeResponse> searchEmployees(String name, RoleType role, EmployeeStatus status,
                                                          int page, int size) {
        log.debug("Searching employees - name: {}, role: {}, status: {}", name, role, status);

        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        String q = name != null && !name.isBlank() ? name.trim() : null;
        Page<Employee> employeesPage = inScope(p -> employeeRepository.lookup(q, status, role, p), pageable);

        return buildPageResponse(employeesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EmployeeResponse> getEmployeesByRole(RoleType role, int page, int size) {
        log.debug("Fetching employees by role: {}", role);

        // The RBAC role (not the free-text position), paged and counted in the database
        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<Employee> employeesPage = inScope(p -> employeeRepository.lookup(null, null, role, p), pageable);

        return buildPageResponse(employeesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EmployeeResponse> getActiveEmployees(int page, int size) {
        log.debug("Fetching active employees");

        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<Employee> employeesPage = inScope(p -> employeeRepository.findByStatus(EmployeeStatus.ACTIVE, p), pageable);

        return buildPageResponse(employeesPage);
    }

    @Override
    public EmployeeResponse updateEmployeeStatus(Long id, EmployeeStatus status) {
        log.debug("Updating employee ID: {} status to: {}", id, status);

        Employee employee = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", id));
        assertInScope(employee);

        EmployeeUserDetails currentUser = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            currentUser = u;
        }
        if (currentUser != null && currentUser.getId().equals(id)
                && (status == EmployeeStatus.INACTIVE || status == EmployeeStatus.SUSPENDED)) {
            throw new BusinessException(
                    "An employee cannot change their own status to INACTIVE or SUSPENDED",
                    "SELF_STATUS_CHANGE_FORBIDDEN");
        }

        assertMayManageAccount(employee);
        if (RbacAdministrationGuard.isSuperAdmin(employee) && employee.getStatus() == EmployeeStatus.ACTIVE
                && status != EmployeeStatus.ACTIVE
                && employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE) <= 1) {
            throw new BusinessException("The last active SUPER_ADMIN cannot be deactivated or suspended",
                    RbacAdministrationGuard.LAST_SUPER_ADMIN);
        }

        EmployeeStatus previous = employee.getStatus();
        employee.setStatus(status);
        if (isDeactivation(previous, status)) {
            // Disabled accounts are already refused on every request; revoking also keeps the old
            // tokens dead if the account is reactivated later.
            employee.revokeTokens();
        }
        Employee updated = employeeRepository.save(employee);

        auditService.log(AuditCategory.EMPLOYEE, id, "STATUS_CHANGE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(),
                "From " + previous + " to " + status);
        log.info("Updated employee ID: {} status to: {}", id, status);
        return employeeMapper.toResponse(updated);
    }

    @Override
    public void resetPassword(Long id, String newPassword) {
        log.debug("Resetting password of employee ID: {}", id);

        Employee employee = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", id));
        assertInScope(employee);
        CurrentEmployee.get().ifPresent(actor -> {
            if (actor.getId().equals(id)) {
                throw new BusinessException("Change your own password with PUT /auth/me/password",
                        "SELF_PASSWORD_RESET_FORBIDDEN");
            }
        });
        assertMayManageAccount(employee);

        employee.setPasswordHash(passwordEncoder.encode(newPassword));
        // A reset ends every existing session of the employee
        employee.revokeTokens();
        employeeRepository.save(employee);

        auditService.log(AuditCategory.EMPLOYEE, id, "PASSWORD_RESET", AuditLevel.CRITICAL,
                resolveCurrentEmployee(), "Password reset by an administrator; existing sessions revoked");
        log.info("Password of employee ID: {} reset; tokens revoked", id);
    }

    /** True when an account moves from ACTIVE to INACTIVE or SUSPENDED. */
    private static boolean isDeactivation(EmployeeStatus from, EmployeeStatus to) {
        return from == EmployeeStatus.ACTIVE && to != null && to != EmployeeStatus.ACTIVE;
    }

    /**
     * Only a SUPER_ADMIN may edit, re-password, change the status of or delete a SUPER_ADMIN's account
     * (403 {@code SUPER_ADMIN_PROTECTED}); calls without an authenticated employee (internal) are not limited.
     */
    private static void assertMayManageAccount(Employee target) {
        if (!RbacAdministrationGuard.isSuperAdmin(target)) {
            return;
        }
        CurrentEmployee.get().ifPresent(actor -> {
            if (!actor.getId().equals(target.getId())
                    && !CurrentEmployee.hasAuthority("ROLE_" + RoleType.SUPER_ADMIN.name())) {
                throw new ForbiddenException("Only a SUPER_ADMIN can change a SUPER_ADMIN's account",
                        RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
            }
        });
    }

    @Override
    @Transactional(readOnly = true)
    public EmployeePerformanceResponse getEmployeePerformance(Long id) {
        return getEmployeePerformance(id, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public EmployeePerformanceResponse getEmployeePerformance(Long id, LocalDate startDate, LocalDate endDate) {
        log.debug("Calculating performance for employee ID: {} ({} .. {})", id, startDate, endDate);

        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("endDate must not be before startDate");
        }

        Employee employee = employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", id));
        assertInScope(employee);

        LocalDateTime from = startDate != null ? startDate.atStartOfDay() : PERFORMANCE_RANGE_MIN;
        LocalDateTime to = endDate != null ? endDate.plusDays(1).atStartOfDay() : PERFORMANCE_RANGE_MAX;

        List<Object[]> rows = saleRepository.summarizeSalesForEmployee(id, from, to);
        Object[] row = rows.isEmpty() ? new Object[]{0L, BigDecimal.ZERO, BigDecimal.ZERO} : rows.get(0);

        long totalSales = row[0] instanceof Number n ? n.longValue() : 0L;
        BigDecimal totalRevenue = row[1] instanceof BigDecimal b ? b : BigDecimal.ZERO;
        BigDecimal totalCommission = row[2] instanceof BigDecimal b ? b : BigDecimal.ZERO;
        BigDecimal averageSalePrice = totalSales > 0
                ? totalRevenue.divide(BigDecimal.valueOf(totalSales), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        return EmployeePerformanceResponse.builder()
                .employeeId(employee.getId())
                .employeeName(employee.getName())
                .position(employee.getPosition())
                .startDate(startDate)
                .endDate(endDate)
                .totalSales(totalSales)
                .totalRevenue(totalRevenue)
                .totalCommission(totalCommission)
                .averageSalePrice(averageSalePrice)
                .build();
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EmployeeLookupResponse> lookupEmployees(String query, RoleType role, EmployeeStatus status,
                                                                int page, int size) {
        String q = StringUtils.hasText(query) ? query.trim() : null;
        Page<Employee> result = inScope(p -> employeeRepository.lookup(q, status, role, p),
                PageRequests.of(page, size, Sort.by("name")));

        List<EmployeeLookupResponse> content = result.getContent().stream()
                .map(e -> EmployeeLookupResponse.builder()
                        .id(e.getId())
                        .name(e.getName())
                        .position(e.getPosition())
                        .status(e.getStatus())
                        .roles(e.getRoles().stream().map(r -> r.getName())
                                .collect(Collectors.toCollection(TreeSet::new)))
                        .build())
                .toList();

        return PageResponse.<EmployeeLookupResponse>builder()
                .content(content)
                .pageNumber(result.getNumber())
                .pageSize(result.getSize())
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .first(result.isFirst())
                .last(result.isLast())
                .build();
    }

    private PageResponse<EmployeeResponse> buildPageResponse(Page<Employee> page) {
        List<EmployeeResponse> content = employeeMapper.toResponseList(page.getContent());

        return PageResponse.<EmployeeResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Employee> findByEmail(String email) {
        return employeeRepository.findByEmail(email);
    }
    // ---- data scope ----

    /**
     * The employee directory follows DEPARTMENT scope only (an employee always sees their own record).
     * Directory queries are small, so a restricted employee's results are filtered in memory and re-paged.
     */
    private boolean visible(DepartmentScope scope, Employee employee) {
        return CurrentEmployee.get().map(me -> me.getId().equals(employee.getId())).orElse(false)
                || scope.allows(employee.getDepartment());
    }

    private void assertInScope(Employee employee) {
        dataScopeFilter.check(scope -> scope.departments() == null || visible(scope.departments(), employee),
                null, null);
    }

    private Page<Employee> inScope(Function<Pageable, Page<Employee>> query, Pageable pageable) {
        Optional<DepartmentScope> scope = dataScopeFilter.departmentRestriction();
        if (scope.isEmpty()) {
            return query.apply(pageable);
        }
        List<Employee> all = query.apply(Pageable.unpaged(pageable.getSort())).getContent().stream()
                .filter(e -> visible(scope.get(), e))
                .toList();
        int from = (int) Math.min(pageable.getOffset(), all.size());
        int to = Math.min(from + pageable.getPageSize(), all.size());
        return new PageImpl<>(all.subList(from, to), pageable, all.size());
    }

}
