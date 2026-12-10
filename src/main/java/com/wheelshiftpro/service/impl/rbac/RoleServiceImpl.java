package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.response.rbac.RoleResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RolePermissions;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.PermissionService;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import com.wheelshiftpro.service.rbac.RoleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Roles are read-only; role assignment is guarded by {@link RbacAdministrationGuard} and audited.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
public class RoleServiceImpl implements RoleService {

    public static final String ROLE_ALREADY_ASSIGNED = "ROLE_ALREADY_ASSIGNED";
    public static final String ROLE_NOT_ASSIGNED = "ROLE_NOT_ASSIGNED";

    private final RoleRepository roleRepository;
    private final EmployeeRepository employeeRepository;
    private final PermissionService permissionService;
    private final RbacAdministrationGuard guard;
    private final AuditService auditService;

    @Cacheable(cacheNames = "roles", key = "'id:' + #a0")
    @Override
    @Transactional(readOnly = true)
    public RoleResponse getRoleById(Long roleId) {
        return mapToResponse(findRole(roleId));
    }

    @Cacheable(cacheNames = "roles", key = "'name:' + #a0")
    @Override
    @Transactional(readOnly = true)
    public RoleResponse getRoleByName(RoleType name) {
        Role role = roleRepository.findByName(name)
                .orElseThrow(() -> new ResourceNotFoundException("Role", "name", name));
        return mapToResponse(role);
    }

    @Cacheable(cacheNames = "roles", key = "'all'")
    @Override
    @Transactional(readOnly = true)
    public List<RoleResponse> getAllRoles() {
        return roleRepository.findAll().stream()
                .sorted(Comparator.comparing(Role::getName))
                .map(this::mapToResponse)
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new)); // cacheable (Redis JSON)
    }

    @Override
    @Transactional(readOnly = true)
    public Set<RoleResponse> getRolesByEmployeeId(Long employeeId) {
        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException("Employee", "id", employeeId);
        }
        return roleRepository.findByEmployeeId(employeeId).stream()
                .sorted(Comparator.comparing(Role::getName))
                .map(this::mapToResponse)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Override
    public void assignRoleToEmployee(Long employeeId, Long roleId) {
        Employee employee = findEmployee(employeeId);
        Role role = findRole(roleId);

        guard.assertMayModify(employee, "roles");
        guard.assertMayManageRole(role.getName());
        if (heldRole(employee, role.getName()).isPresent()) {
            throw new BusinessException("Employee " + employeeId + " already has the role " + role.getName(),
                    ROLE_ALREADY_ASSIGNED);
        }

        employee.addRole(role);
        employeeRepository.save(employee);
        log.info("Role {} assigned to employee {} by {}", role.getName(), employeeId, guard.actorId());

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "ASSIGN_ROLE",
                AuditLevel.CRITICAL, actor(), "Role " + role.getName() + " assigned to employee " + employeeId);
    }

    @Override
    public void removeRoleFromEmployee(Long employeeId, Long roleId) {
        Employee employee = findEmployee(employeeId);
        Role role = findRole(roleId);

        guard.assertMayModify(employee, "roles");
        guard.assertMayManageRole(role.getName());
        Role held = heldRole(employee, role.getName()).orElseThrow(() -> new BusinessException(
                "Employee " + employeeId + " does not have the role " + role.getName(), ROLE_NOT_ASSIGNED));
        guard.assertNotLastSuperAdmin(employee, role.getName());

        employee.removeRole(held);
        employeeRepository.save(employee);
        log.info("Role {} removed from employee {} by {}", role.getName(), employeeId, guard.actorId());

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "REMOVE_ROLE",
                AuditLevel.CRITICAL, actor(), "Role " + role.getName() + " removed from employee " + employeeId);
    }

    private static Optional<Role> heldRole(Employee employee, RoleType name) {
        return employee.getRoles().stream().filter(r -> r.getName() == name).findFirst();
    }

    private Employee findEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
    }

    private Role findRole(Long roleId) {
        return roleRepository.findById(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role", "id", roleId));
    }

    private Employee actor() {
        return employeeRepository.getReferenceById(guard.actorId());
    }

    private RoleResponse mapToResponse(Role role) {
        return RoleResponse.builder()
                .id(role.getId())
                .name(role.getName())
                .description(role.getDescription())
                .isSystem(role.getIsSystem())
                .permissions(new LinkedHashSet<>(permissionService.describe(RolePermissions.of(role.getName()))))
                .createdAt(role.getCreatedAt())
                .updatedAt(role.getUpdatedAt())
                .build();
    }
}
