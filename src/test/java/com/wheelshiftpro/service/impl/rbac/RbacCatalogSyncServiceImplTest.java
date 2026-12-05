package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.EmployeePermission;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.rbac.EmployeePermissionRepository;
import com.wheelshiftpro.repository.rbac.PermissionRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RolePermissions;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.RbacCatalogSyncService.SyncReport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.wheelshiftpro.security.RbacTestSupport.employee;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The synchroniser against an in-memory "database" kept in lists behind mocked repositories.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RbacCatalogSyncServiceImplTest {

    @Mock PermissionRepository permissionRepository;
    @Mock RoleRepository roleRepository;
    @Mock EmployeePermissionRepository employeePermissionRepository;
    @Mock AuditService auditService;
    @Mock PlatformTransactionManager transactionManager;

    RbacCatalogSyncServiceImpl sync;
    final List<Permission> permissions = new ArrayList<>();
    final List<Role> roles = new ArrayList<>();
    final List<EmployeePermission> grants = new ArrayList<>();
    long nextId = 1000;

    @BeforeEach
    void setUp() {
        sync = new RbacCatalogSyncServiceImpl(permissionRepository, roleRepository, employeePermissionRepository,
                auditService, transactionManager);
        when(permissionRepository.findAll()).thenAnswer(inv -> new ArrayList<>(permissions));
        when(permissionRepository.save(any())).thenAnswer(inv -> {
            Permission p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(nextId++);
                permissions.add(p);
            }
            return p;
        });
        org.mockito.Mockito.doAnswer(inv -> permissions.remove((Permission) inv.getArgument(0)))
                .when(permissionRepository).delete(any());
        when(roleRepository.findAll()).thenAnswer(inv -> new ArrayList<>(roles));
        when(roleRepository.save(any())).thenAnswer(inv -> {
            Role r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(nextId++);
                roles.add(r);
            }
            return r;
        });
        when(employeePermissionRepository.findByPermissionId(anyLong())).thenAnswer(inv -> grants.stream()
                .filter(g -> g.getPermission().getId().equals(inv.getArgument(0))).toList());
        org.mockito.Mockito.doAnswer(inv -> grants.removeAll((List<?>) inv.getArgument(0)))
                .when(employeePermissionRepository).deleteAll(any());
    }

    private Set<String> roleCodes(RoleType type) {
        return roles.stream().filter(r -> r.getName() == type).findFirst().orElseThrow()
                .getPermissions().stream().map(Permission::getName).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("an empty database gets the whole catalog, six system roles and the matrix")
    void fromEmpty() {
        SyncReport report = sync.synchronize();

        assertThat(report.createdPermissions()).hasSize(PermissionCode.values().length);
        assertThat(report.createdRoles()).hasSize(RoleType.values().length);
        assertThat(permissions).extracting(Permission::getName)
                .containsExactlyInAnyOrderElementsOf(List.of(PermissionCode.values()).stream().map(PermissionCode::code).toList());
        for (RoleType type : RoleType.values()) {
            assertThat(roleCodes(type)).as(type.name()).isEqualTo(RolePermissions.of(type).stream()
                    .map(PermissionCode::code).collect(Collectors.toSet()));
        }
    }

    @Test
    @DisplayName("idempotent: a second run changes nothing")
    void idempotent() {
        sync.synchronize();
        org.mockito.Mockito.clearInvocations(permissionRepository, roleRepository, employeePermissionRepository, auditService);

        SyncReport second = sync.synchronize();

        assertThat(second.changedAnything()).isFalse();
        verify(permissionRepository, never()).save(any());
        verify(permissionRepository, never()).delete(any());
        verify(roleRepository, never()).save(any());
        verify(auditService, never()).log(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("V5 leftovers: stale permissions and their custom grants are removed (logged + audited), "
            + "role rows corrected, descriptions refreshed")
    void legacySeed() {
        sync.synchronize();
        Permission stale = Permission.builder().id(1L).name("cars:manage").resource("cars").action("manage").build();
        permissions.add(stale);
        Role sales = roles.stream().filter(r -> r.getName() == RoleType.SALES).findFirst().orElseThrow();
        sales.getPermissions().add(stale);                              // seeded on a role
        sales.getPermissions().removeIf(p -> p.getName().equals("events:delete"));
        permissions.stream().filter(p -> p.getName().equals("cars:read")).findFirst().orElseThrow().setDescription("old");
        Employee e = employee(9L, RoleType.SALES);
        EmployeePermission grant = new EmployeePermission();
        grant.setEmployee(e);
        grant.setPermission(stale);
        grants.add(grant);

        SyncReport report = sync.synchronize();

        assertThat(report.removedPermissions()).containsExactly("cars:manage");
        assertThat(report.removedCustomGrants()).isEqualTo(1);
        assertThat(report.updatedPermissions()).containsExactly("cars:read");
        assertThat(report.updatedRoles()).containsExactly("SALES");
        assertThat(grants).isEmpty();
        assertThat(permissions).extracting(Permission::getName).doesNotContain("cars:manage");
        assertThat(roleCodes(RoleType.SALES)).contains("events:delete").doesNotContain("cars:manage");
        verify(auditService).log(any(), eq(9L), eq("REVOKE_PERMISSION"), eq(AuditLevel.CRITICAL), any(), anyString());
        assertThat(new HashSet<>(roleCodes(RoleType.SUPER_ADMIN))).hasSize(PermissionCode.values().length);
    }
}
