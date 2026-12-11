package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.response.rbac.PermissionResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.EmployeePermissionRepository;
import com.wheelshiftpro.repository.rbac.PermissionRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RolePermissions;
import com.wheelshiftpro.service.rbac.PermissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Catalog and matrix come from code; the database rows only contribute their ids (and timestamps), which
 * custom grants reference.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PermissionServiceImpl implements PermissionService {

    public static final String UNKNOWN_PERMISSION = "UNKNOWN_PERMISSION";

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeePermissionRepository employeePermissionRepository;

    @Cacheable(cacheNames = "permissions", key = "'all'")
    @Override
    public List<PermissionResponse> getAllPermissions() {
        return describe(EnumSet.allOf(PermissionCode.class));
    }

    @Override
    public PermissionResponse getPermissionById(Long permissionId) {
        Permission row = permissionRepository.findById(permissionId)
                .orElseThrow(() -> new ResourceNotFoundException("Permission", "id", permissionId));
        PermissionCode code = PermissionCode.fromCode(row.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Permission", "id", permissionId));
        return toResponse(code, row);
    }

    @Override
    public PermissionResponse getPermissionByName(String name) {
        PermissionCode code = PermissionCode.fromCode(name)
                .orElseThrow(() -> new ResourceNotFoundException("Permission", "name", name));
        return describe(List.of(code)).get(0);
    }

    @Cacheable(cacheNames = "permissions", key = "'role:' + #a0")
    @Override
    public List<PermissionResponse> getPermissionsByRoleId(Long roleId) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role", "id", roleId));
        return describe(RolePermissions.of(role.getName()));
    }

    @Override
    public List<PermissionResponse> getPermissionsByEmployeeId(Long employeeId) {
        return describe(getEmployeePermissions(employeeId).stream()
                .map(c -> PermissionCode.fromCode(c).orElseThrow())
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(PermissionCode.class))));
    }

    @Override
    public Set<String> getEmployeePermissions(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
        Set<RoleType> roles = employee.getRoles().stream().map(Role::getName)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(RoleType.class)));
        return RolePermissions.effective(roles, employeePermissionRepository.findPermissionNamesByEmployeeId(employeeId));
    }

    @Override
    public Map<RoleType, List<String>> getRolePermissionMatrix() {
        Map<RoleType, List<String>> matrix = new EnumMap<>(RoleType.class);
        Arrays.stream(RoleType.values()).forEach(role -> matrix.put(role,
                RolePermissions.of(role).stream().map(PermissionCode::code).toList()));
        return matrix;
    }

    @Override
    public List<PermissionResponse> describe(Collection<PermissionCode> codes) {
        Map<String, Permission> rows = permissionRepository.findAll().stream()
                .collect(Collectors.toMap(Permission::getName, Function.identity(), (a, b) -> a));
        EnumSet<PermissionCode> ordered = codes.isEmpty() ? EnumSet.noneOf(PermissionCode.class) : EnumSet.copyOf(codes);
        return ordered.stream().map(code -> toResponse(code, rows.get(code.code())))
                .collect(Collectors.toCollection(java.util.ArrayList::new)); // cacheable (Redis JSON)
    }

    @Override
    public PermissionCode requireCatalogPermission(String code) {
        return PermissionCode.fromCode(code).orElseThrow(() -> new InvalidRequestException(
                "Unknown permission '" + code + "': only permissions from the catalog (GET /api/v1/rbac/permissions) can be granted",
                UNKNOWN_PERMISSION));
    }

    static PermissionResponse toResponse(PermissionCode code, Permission row) {
        return PermissionResponse.builder()
                .id(row != null ? row.getId() : null)
                .resource(code.resource())
                .action(code.action())
                .name(code.code())
                .group(code.group())
                .description(code.description())
                .createdAt(row != null ? row.getCreatedAt() : null)
                .updatedAt(row != null ? row.getUpdatedAt() : null)
                .build();
    }
}
