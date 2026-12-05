package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.response.rbac.PermissionResponse;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.EmployeePermissionRepository;
import com.wheelshiftpro.repository.rbac.PermissionRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RolePermissions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.wheelshiftpro.security.RbacTestSupport.employee;
import static com.wheelshiftpro.security.RbacTestSupport.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("PermissionServiceImpl")
class PermissionServiceImplTest {

    @Mock private PermissionRepository permissionRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private EmployeePermissionRepository employeePermissionRepository;
    @InjectMocks private PermissionServiceImpl service;

    private static Permission row(long id, String name) {
        Permission p = Permission.builder().id(id).name(name).resource("x").action("y").build();
        return p;
    }

    @Test
    @DisplayName("the catalog comes from code, in catalog order, with database ids where the row exists")
    void catalog() {
        when(permissionRepository.findAll()).thenReturn(List.of(row(11, "cars:read"), row(99, "cars:manage")));

        List<PermissionResponse> all = service.getAllPermissions();

        assertThat(all).extracting(PermissionResponse::getName)
                .containsExactlyElementsOf(Arrays.stream(PermissionCode.values()).map(PermissionCode::code).toList());
        assertThat(all.get(0).getId()).isEqualTo(11L);
        assertThat(all.get(0).getGroup()).isEqualTo("Vehicles");
        assertThat(all.get(0).getResource()).isEqualTo("cars");
        assertThat(all.get(0).getAction()).isEqualTo("read");
        assertThat(all).extracting(PermissionResponse::getName).doesNotContain("cars:manage");
    }

    @Test
    @DisplayName("by name: catalog code → found; anything else → 404")
    void byName() {
        when(permissionRepository.findAll()).thenReturn(List.of());
        assertThat(service.getPermissionByName("rbac:roles:assign").getDescription()).isNotBlank();
        assertThatThrownBy(() -> service.getPermissionByName("cars:manage")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("by id: a row outside the catalog is not served")
    void byId() {
        when(permissionRepository.findById(99L)).thenReturn(Optional.of(row(99, "cars:manage")));
        assertThatThrownBy(() -> service.getPermissionById(99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("unknown code → 422 UNKNOWN_PERMISSION")
    void requireCatalogPermission() {
        assertThat(service.requireCatalogPermission(" clients:read ")).isEqualTo(PermissionCode.CLIENTS_READ);
        assertThatThrownBy(() -> service.requireCatalogPermission("reports:export"))
                .isInstanceOf(InvalidRequestException.class)
                .extracting(e -> ((InvalidRequestException) e).getErrorCode()).isEqualTo("UNKNOWN_PERMISSION");
    }

    @Test
    @DisplayName("effective permissions = matrix of the roles + catalog custom grants")
    void effective() {
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(employee(5L, RoleType.INSPECTOR)));
        when(employeePermissionRepository.findPermissionNamesByEmployeeId(5L)).thenReturn(Set.of("inquiries:read", "legacy:thing"));

        Set<String> codes = service.getEmployeePermissions(5L);

        assertThat(codes).contains("inspections:create", "inquiries:read").doesNotContain("legacy:thing", "sales:read");
        assertThat(codes).hasSize(RolePermissions.of(RoleType.INSPECTOR).size() + 1);
    }

    @Test
    @DisplayName("permissions of a role and the full matrix come from RolePermissions")
    void roleAndMatrix() {
        when(roleRepository.findById(5L)).thenReturn(Optional.of(role(RoleType.FINANCE)));
        when(permissionRepository.findAll()).thenReturn(List.of());

        assertThat(service.getPermissionsByRoleId(5L)).hasSize(RolePermissions.of(RoleType.FINANCE).size());
        Map<RoleType, List<String>> matrix = service.getRolePermissionMatrix();
        assertThat(matrix).containsOnlyKeys(RoleType.values());
        assertThat(matrix.get(RoleType.SUPER_ADMIN)).hasSize(PermissionCode.values().length);
    }
}
