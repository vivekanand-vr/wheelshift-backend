package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.request.rbac.EmployeePermissionRequest;
import com.wheelshiftpro.dto.response.rbac.EmployeePermissionResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.EmployeePermission;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.rbac.EmployeePermissionMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.EmployeePermissionRepository;
import com.wheelshiftpro.repository.rbac.PermissionRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.EmployeePermissionService;
import com.wheelshiftpro.service.rbac.PermissionService;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Custom (per-employee) grants of catalog permissions.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
public class EmployeePermissionServiceImpl implements EmployeePermissionService {

    private final EmployeePermissionRepository employeePermissionRepository;
    private final EmployeeRepository employeeRepository;
    private final PermissionRepository permissionRepository;
    private final EmployeePermissionMapper employeePermissionMapper;
    private final PermissionService permissionService;
    private final RbacAdministrationGuard guard;
    private final AuditService auditService;

    @Override
    public EmployeePermissionResponse assignPermissionToEmployee(Long employeeId, EmployeePermissionRequest request) {
        Employee employee = findEmployee(employeeId);
        PermissionCode code = resolve(request);

        guard.assertMayModify(employee, "permissions");
        guard.assertMayGrant(code);

        Permission permission = permissionRow(code);
        if (permission.getId() != null
                && employeePermissionRepository.existsByEmployeeIdAndPermissionId(employeeId, permission.getId())) {
            throw new DuplicateResourceException("Permission " + code.code()
                    + " is already granted to employee " + employeeId);
        }

        Employee grantedBy = employeeRepository.getReferenceById(guard.actorId());
        EmployeePermission grant = new EmployeePermission();
        grant.setEmployee(employee);
        grant.setPermission(permission);
        grant.setGrantedBy(grantedBy);
        grant.setReason(request.getReason());
        EmployeePermission saved = employeePermissionRepository.save(grant);

        log.info("Custom permission {} granted to employee {} by {}", code.code(), employeeId, guard.actorId());
        auditService.log(AuditCategory.EMPLOYEE, employeeId, "GRANT_PERMISSION", AuditLevel.CRITICAL, grantedBy,
                "Permission " + code.code() + " granted to employee " + employeeId
                        + (request.getReason() != null ? " (" + request.getReason() + ")" : ""));

        return employeePermissionMapper.toResponse(saved);
    }

    @Override
    public void removePermissionFromEmployee(Long employeeId, String permission) {
        Employee employee = findEmployee(employeeId);
        Permission row = findRow(permission);
        PermissionCode code = PermissionCode.fromCode(row.getName()).orElse(null);

        guard.assertMayModify(employee, "permissions");
        if (code != null) {
            guard.assertMayGrant(code); // you may only revoke what you may grant
        }

        EmployeePermission grant = employeePermissionRepository
                .findByEmployeeIdAndPermissionId(employeeId, row.getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Employee " + employeeId + " has no custom grant of " + row.getName()));
        employeePermissionRepository.delete(grant);

        log.info("Custom permission {} revoked from employee {} by {}", row.getName(), employeeId, guard.actorId());
        auditService.log(AuditCategory.EMPLOYEE, employeeId, "REVOKE_PERMISSION", AuditLevel.CRITICAL,
                employeeRepository.getReferenceById(guard.actorId()),
                "Permission " + row.getName() + " revoked from employee " + employeeId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EmployeePermissionResponse> getEmployeeCustomPermissions(Long employeeId) {
        requireEmployeeExists(employeeId);
        return employeePermissionRepository.findByEmployeeId(employeeId).stream()
                .map(employeePermissionMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> getEmployeeCustomPermissionNames(Long employeeId) {
        requireEmployeeExists(employeeId);
        return new TreeSet<>(employeePermissionRepository.findPermissionNamesByEmployeeId(employeeId));
    }

    @Override
    public void removeAllCustomPermissions(Long employeeId) {
        Employee employee = findEmployee(employeeId);
        guard.assertMayModify(employee, "permissions");
        List<EmployeePermission> grants = employeePermissionRepository.findByEmployeeId(employeeId);
        grants.forEach(g -> PermissionCode.fromCode(g.getPermission().getName()).ifPresent(guard::assertMayGrant));

        int deleted = employeePermissionRepository.deleteByEmployeeId(employeeId);
        log.info("Removed {} custom permissions from employee {}", deleted, employeeId);
        auditService.log(AuditCategory.EMPLOYEE, employeeId, "REVOKE_ALL_PERMISSIONS", AuditLevel.CRITICAL,
                employeeRepository.getReferenceById(guard.actorId()),
                deleted + " custom permission(s) revoked from employee " + employeeId);
    }

    @Override
    @Transactional(readOnly = true)
    public EmployeePermissionResponse getEmployeePermissionById(Long id) {
        EmployeePermission grant = employeePermissionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("EmployeePermission", "id", id));
        return employeePermissionMapper.toResponse(grant);
    }

    /** The code wins; {@code permissionId} is accepted for older clients. */
    private PermissionCode resolve(EmployeePermissionRequest request) {
        if (request.getPermission() != null && !request.getPermission().isBlank()) {
            return permissionService.requireCatalogPermission(request.getPermission());
        }
        if (request.getPermissionId() != null) {
            Permission row = permissionRepository.findById(request.getPermissionId())
                    .orElseThrow(() -> new InvalidRequestException(
                            "No permission with id " + request.getPermissionId(), PermissionServiceImpl.UNKNOWN_PERMISSION));
            return permissionService.requireCatalogPermission(row.getName());
        }
        throw new InvalidRequestException("Give the permission code (\"permission\": \"clients:read\")",
                PermissionServiceImpl.UNKNOWN_PERMISSION);
    }

    /** The row for a catalog permission; created if the startup synchroniser has not written it yet. */
    private Permission permissionRow(PermissionCode code) {
        return permissionRepository.findByName(code.code()).orElseGet(() -> permissionRepository.save(
                Permission.builder().name(code.code()).resource(code.resource()).action(code.action())
                        .description(code.description()).build()));
    }

    /** By numeric id, else by code. */
    private Permission findRow(String permission) {
        if (permission != null && permission.chars().allMatch(Character::isDigit) && !permission.isEmpty()) {
            Long id = Long.valueOf(permission);
            return permissionRepository.findById(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Permission", "id", id));
        }
        return permissionRepository.findByName(permission)
                .orElseThrow(() -> new ResourceNotFoundException("Permission", "name", permission));
    }

    private Employee findEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
    }

    private void requireEmployeeExists(Long employeeId) {
        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException("Employee", "id", employeeId);
        }
    }
}
