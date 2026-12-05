package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.request.rbac.EmployeePermissionRequest;
import com.wheelshiftpro.dto.response.rbac.EmployeePermissionResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.EmployeePermission;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.rbac.EmployeePermissionMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.EmployeePermissionRepository;
import com.wheelshiftpro.repository.rbac.PermissionRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static com.wheelshiftpro.security.RbacTestSupport.employee;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("EmployeePermissionServiceImpl (custom grants)")
class EmployeePermissionServiceImplTest {

    @Mock private EmployeePermissionRepository employeePermissionRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private PermissionRepository permissionRepository;
    @Mock private EmployeePermissionMapper mapper;
    @Mock private AuditService auditService;
    @Mock private com.wheelshiftpro.repository.rbac.RoleRepository roleRepository;

    private EmployeePermissionServiceImpl service;

    private final Employee superAdmin = employee(1L, RoleType.SUPER_ADMIN);
    private final Employee admin = employee(2L, RoleType.ADMIN);
    private final Employee inspector = employee(5L, RoleType.INSPECTOR);

    @BeforeEach
    void setUp() {
        PermissionServiceImpl permissionService = new PermissionServiceImpl(permissionRepository, roleRepository,
                employeeRepository, employeePermissionRepository);
        service = new EmployeePermissionServiceImpl(employeePermissionRepository, employeeRepository, permissionRepository,
                mapper, permissionService, new RbacAdministrationGuard(employeeRepository), auditService);
        for (Employee e : List.of(superAdmin, admin, inspector)) {
            when(employeeRepository.findById(e.getId())).thenReturn(Optional.of(e));
            when(employeeRepository.existsById(e.getId())).thenReturn(true);
        }
        when(employeeRepository.getReferenceById(anyLong())).thenAnswer(inv -> employee(inv.getArgument(0)));
        long id = 1;
        for (PermissionCode code : PermissionCode.values()) {
            Permission row = Permission.builder().id(id++).name(code.code()).resource(code.resource())
                    .action(code.action()).build();
            when(permissionRepository.findByName(code.code())).thenReturn(Optional.of(row));
            when(permissionRepository.findById(row.getId())).thenReturn(Optional.of(row));
        }
        when(employeePermissionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toResponse(any())).thenAnswer(inv -> {
            EmployeePermission g = inv.getArgument(0);
            return EmployeePermissionResponse.builder().employeeId(g.getEmployee().getId())
                    .permissionName(g.getPermission().getName())
                    .grantedBy(g.getGrantedBy() != null ? g.getGrantedBy().getId() : null).build();
        });
    }

    @AfterEach
    void tearDown() {
        RbacTestSupport.clear();
    }

    private static EmployeePermissionRequest code(String code) {
        return EmployeePermissionRequest.builder().permission(code).reason("cover").build();
    }

    private static void assertForbidden(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOf(ForbiddenException.class)
                .extracting(e -> ((ForbiddenException) e).getErrorCode()).isEqualTo(code);
    }

    @Test
    @DisplayName("SUPER_ADMIN grants a catalog permission by code; grantedBy = actor; audited CRITICAL")
    void grantByCode() {
        RbacTestSupport.authenticate(superAdmin);

        EmployeePermissionResponse r = service.assignPermissionToEmployee(5L, code("inquiries:read"));

        assertThat(r.getPermissionName()).isEqualTo("inquiries:read");
        assertThat(r.getGrantedBy()).isEqualTo(1L);
        verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("GRANT_PERMISSION"), eq(AuditLevel.CRITICAL),
                any(), anyString());
    }

    @Test
    @DisplayName("permissionId is still accepted")
    void grantById() {
        RbacTestSupport.authenticate(superAdmin);
        long id = PermissionCode.CLIENTS_WRITE.ordinal() + 1;

        assertThat(service.assignPermissionToEmployee(5L, EmployeePermissionRequest.builder().permissionId(id).build())
                .getPermissionName()).isEqualTo("clients:write");
    }

    @Test
    @DisplayName("codes outside the catalog → 422 UNKNOWN_PERMISSION (nothing can be invented)")
    void unknownCode() {
        RbacTestSupport.authenticate(superAdmin);

        for (EmployeePermissionRequest bad : List.of(code("reports:export"), code("cars:manage"),
                EmployeePermissionRequest.builder().build(), EmployeePermissionRequest.builder().permissionId(9999L).build())) {
            assertThatThrownBy(() -> service.assignPermissionToEmployee(5L, bad))
                    .isInstanceOf(InvalidRequestException.class)
                    .extracting(e -> ((InvalidRequestException) e).getErrorCode()).isEqualTo("UNKNOWN_PERMISSION");
        }
        verify(employeePermissionRepository, never()).save(any());
    }

    @Test
    @DisplayName("nobody grants themselves a permission (403 SELF_MODIFICATION_FORBIDDEN)")
    void noSelfGrant() {
        RbacTestSupport.authenticate(superAdmin);
        assertForbidden(() -> service.assignPermissionToEmployee(1L, code("clients:write")),
                RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
    }

    @Test
    @DisplayName("a non-SUPER_ADMIN granter: only permissions they hold, never rbac:*, never to a SUPER_ADMIN")
    void nonSuperAdminGranter() {
        RbacTestSupport.authenticate(admin, "rbac:permissions:grant");

        assertThat(service.assignPermissionToEmployee(5L, code("clients:write"))).isNotNull();
        assertForbidden(() -> service.assignPermissionToEmployee(5L, code("transactions:update")),
                RbacAdministrationGuard.PERMISSION_NOT_HELD);
        assertForbidden(() -> service.assignPermissionToEmployee(5L, code("rbac:scopes:manage")),
                RbacAdministrationGuard.RBAC_PERMISSION_GRANT_FORBIDDEN);
        assertForbidden(() -> service.assignPermissionToEmployee(1L, code("clients:write")),
                RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
    }

    @Test
    @DisplayName("SUPER_ADMIN may grant RBAC permissions")
    void superAdminGrantsRbac() {
        RbacTestSupport.authenticate(superAdmin);
        assertThat(service.assignPermissionToEmployee(2L, code("rbac:permissions:grant"))).isNotNull();
    }

    @Test
    @DisplayName("already granted → 409")
    void duplicate() {
        RbacTestSupport.authenticate(superAdmin);
        when(employeePermissionRepository.existsByEmployeeIdAndPermissionId(eq(5L), anyLong())).thenReturn(true);

        assertThatThrownBy(() -> service.assignPermissionToEmployee(5L, code("inquiries:read")))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    @DisplayName("revoke by code or id; same guards; audited")
    void revoke() {
        RbacTestSupport.authenticate(superAdmin);
        Permission row = permissionRepository.findByName("inquiries:read").orElseThrow();
        EmployeePermission grant = new EmployeePermission();
        grant.setEmployee(inspector);
        grant.setPermission(row);
        when(employeePermissionRepository.findByEmployeeIdAndPermissionId(5L, row.getId())).thenReturn(Optional.of(grant));

        service.removePermissionFromEmployee(5L, "inquiries:read");
        service.removePermissionFromEmployee(5L, String.valueOf(row.getId()));

        verify(employeePermissionRepository, org.mockito.Mockito.times(2)).delete(grant);
        verify(auditService, org.mockito.Mockito.times(2)).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("REVOKE_PERMISSION"),
                eq(AuditLevel.CRITICAL), any(), anyString());
        assertThatThrownBy(() -> service.removePermissionFromEmployee(5L, "clients:write"))
                .isInstanceOf(ResourceNotFoundException.class);

        RbacTestSupport.authenticate(admin, "rbac:permissions:grant");
        assertForbidden(() -> service.removePermissionFromEmployee(1L, "inquiries:read"),
                RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
    }

    @Test
    @DisplayName("revoking all is guarded too and audited")
    void revokeAll() {
        RbacTestSupport.authenticate(admin, "rbac:permissions:grant");
        Permission rbacRead = permissionRepository.findByName("rbac:read").orElseThrow();
        EmployeePermission grant = new EmployeePermission();
        grant.setEmployee(inspector);
        grant.setPermission(rbacRead);
        when(employeePermissionRepository.findByEmployeeId(5L)).thenReturn(List.of(grant));

        // the ADMIN may not revoke an rbac:* grant a SUPER_ADMIN made
        assertForbidden(() -> service.removeAllCustomPermissions(5L), RbacAdministrationGuard.RBAC_PERMISSION_GRANT_FORBIDDEN);

        RbacTestSupport.authenticate(superAdmin);
        when(employeePermissionRepository.deleteByEmployeeId(5L)).thenReturn(1);
        service.removeAllCustomPermissions(5L);
        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("REVOKE_ALL_PERMISSIONS"), eq(AuditLevel.CRITICAL),
                any(), details.capture());
        assertThat(details.getValue()).contains("1 custom permission");
    }
}
