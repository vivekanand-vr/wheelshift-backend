package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.response.rbac.PermissionResponse;
import com.wheelshiftpro.dto.response.rbac.RoleResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import com.wheelshiftpro.security.RolePermissions;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.PermissionService;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static com.wheelshiftpro.security.RbacTestSupport.employee;
import static com.wheelshiftpro.security.RbacTestSupport.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("RoleServiceImpl")
class RoleServiceImplTest {

    @Mock private RoleRepository roleRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private PermissionService permissionService;
    @Mock private AuditService auditService;

    private RoleServiceImpl roleService;

    private final Employee superAdmin = employee(1L, RoleType.SUPER_ADMIN);
    private final Employee admin = employee(2L, RoleType.ADMIN);

    @BeforeEach
    void setUp() {
        roleService = new RoleServiceImpl(roleRepository, employeeRepository, permissionService,
                new RbacAdministrationGuard(employeeRepository), auditService);
        when(permissionService.describe(any())).thenAnswer(inv -> ((Collection<PermissionCode>) inv.getArgument(0))
                .stream().map(c -> PermissionResponse.builder().name(c.code()).build()).toList());
        for (RoleType t : RoleType.values()) {
            when(roleRepository.findById((long) t.ordinal() + 1)).thenReturn(Optional.of(role(t)));
        }
        when(employeeRepository.getReferenceById(any())).thenAnswer(inv -> employee(inv.getArgument(0)));
    }

    @AfterEach
    void tearDown() {
        RbacTestSupport.clear();
    }

    private static long id(RoleType t) {
        return t.ordinal() + 1;
    }

    private void given(Employee e) {
        when(employeeRepository.findById(e.getId())).thenReturn(Optional.of(e));
    }

    private static void assertForbidden(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOf(ForbiddenException.class)
                .extracting(e -> ((ForbiddenException) e).getErrorCode()).isEqualTo(code);
    }

    @Nested
    @DisplayName("reading roles")
    class Reading {

        @Test
        @DisplayName("a role's permissions come from the code matrix")
        void permissionsFromMatrix() {
            RoleResponse finance = roleService.getRoleById(id(RoleType.FINANCE));

            assertThat(finance.getPermissions()).extracting(PermissionResponse::getName)
                    .containsExactlyInAnyOrderElementsOf(RolePermissions.of(RoleType.FINANCE).stream()
                            .map(PermissionCode::code).toList());
        }

        @Test
        @DisplayName("all roles, sorted by RoleType")
        void allRoles() {
            when(roleRepository.findAll()).thenReturn(List.of(role(RoleType.SALES), role(RoleType.SUPER_ADMIN)));

            assertThat(roleService.getAllRoles()).extracting(RoleResponse::getName)
                    .containsExactly(RoleType.SUPER_ADMIN, RoleType.SALES);
        }

        @Test
        @DisplayName("unknown role → 404")
        void unknown() {
            assertThatThrownBy(() -> roleService.getRoleById(99L)).isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("assignRoleToEmployee")
    class Assign {

        @Test
        @DisplayName("ADMIN assigns SALES to another employee; audited CRITICAL")
        void happyPath() {
            Employee target = employee(5L, RoleType.INSPECTOR);
            given(target);
            RbacTestSupport.authenticate(admin);

            roleService.assignRoleToEmployee(5L, id(RoleType.SALES));

            assertThat(target.getRoles()).extracting(Role::getName).contains(RoleType.SALES, RoleType.INSPECTOR);
            verify(employeeRepository).save(target);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("ASSIGN_ROLE"),
                    eq(AuditLevel.CRITICAL), any(), anyString());
        }

        @Test
        @DisplayName("ADMIN cannot assign SUPER_ADMIN or ADMIN (403 PRIVILEGED_ROLE_FORBIDDEN)")
        void adminCannotAssignPrivileged() {
            given(employee(5L, RoleType.SALES));
            RbacTestSupport.authenticate(admin);

            assertForbidden(() -> roleService.assignRoleToEmployee(5L, id(RoleType.SUPER_ADMIN)),
                    RbacAdministrationGuard.PRIVILEGED_ROLE_FORBIDDEN);
            assertForbidden(() -> roleService.assignRoleToEmployee(5L, id(RoleType.ADMIN)),
                    RbacAdministrationGuard.PRIVILEGED_ROLE_FORBIDDEN);
            verify(employeeRepository, never()).save(any());
        }

        @Test
        @DisplayName("ADMIN cannot assign anything to themselves (403 SELF_MODIFICATION_FORBIDDEN)")
        void adminCannotSelfAssign() {
            given(admin);
            RbacTestSupport.authenticate(admin);

            assertForbidden(() -> roleService.assignRoleToEmployee(2L, id(RoleType.SUPER_ADMIN)),
                    RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
            assertForbidden(() -> roleService.assignRoleToEmployee(2L, id(RoleType.FINANCE)),
                    RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
        }

        @Test
        @DisplayName("ADMIN cannot change a SUPER_ADMIN's roles (403 SUPER_ADMIN_PROTECTED)")
        void adminCannotTouchSuperAdmin() {
            given(superAdmin);
            RbacTestSupport.authenticate(admin);

            assertForbidden(() -> roleService.assignRoleToEmployee(1L, id(RoleType.SALES)),
                    RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
        }

        @Test
        @DisplayName("SUPER_ADMIN assigns ADMIN")
        void superAdminAssignsAdmin() {
            Employee target = employee(5L, RoleType.SALES);
            given(target);
            RbacTestSupport.authenticate(superAdmin);

            roleService.assignRoleToEmployee(5L, id(RoleType.ADMIN));

            assertThat(target.getRoles()).extracting(Role::getName).contains(RoleType.ADMIN);
        }

        @Test
        @DisplayName("already held → 409 ROLE_ALREADY_ASSIGNED")
        void alreadyAssigned() {
            given(employee(5L, RoleType.SALES));
            RbacTestSupport.authenticate(admin);

            assertThatThrownBy(() -> roleService.assignRoleToEmployee(5L, id(RoleType.SALES)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(RoleServiceImpl.ROLE_ALREADY_ASSIGNED);
        }

        @Test
        @DisplayName("unknown employee or role → 404")
        void notFound() {
            RbacTestSupport.authenticate(admin);
            assertThatThrownBy(() -> roleService.assignRoleToEmployee(99L, id(RoleType.SALES)))
                    .isInstanceOf(ResourceNotFoundException.class);
            given(employee(5L));
            assertThatThrownBy(() -> roleService.assignRoleToEmployee(5L, 99L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("removeRoleFromEmployee")
    class Remove {

        @Test
        @DisplayName("ADMIN removes SALES from another employee; audited CRITICAL")
        void happyPath() {
            Employee target = employee(5L, RoleType.SALES, RoleType.FINANCE);
            given(target);
            RbacTestSupport.authenticate(admin);

            roleService.removeRoleFromEmployee(5L, id(RoleType.SALES));

            assertThat(target.getRoles()).extracting(Role::getName).containsExactly(RoleType.FINANCE);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("REMOVE_ROLE"),
                    eq(AuditLevel.CRITICAL), any(), anyString());
        }

        @Test
        @DisplayName("ADMIN cannot remove ADMIN from another admin (403 PRIVILEGED_ROLE_FORBIDDEN)")
        void adminCannotDemoteAdmin() {
            given(employee(6L, RoleType.ADMIN));
            RbacTestSupport.authenticate(admin);

            assertForbidden(() -> roleService.removeRoleFromEmployee(6L, id(RoleType.ADMIN)),
                    RbacAdministrationGuard.PRIVILEGED_ROLE_FORBIDDEN);
        }

        @Test
        @DisplayName("not held → 409 ROLE_NOT_ASSIGNED")
        void notAssigned() {
            given(employee(5L, RoleType.SALES));
            RbacTestSupport.authenticate(admin);

            assertThatThrownBy(() -> roleService.removeRoleFromEmployee(5L, id(RoleType.FINANCE)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(RoleServiceImpl.ROLE_NOT_ASSIGNED);
        }

        @Test
        @DisplayName("the last SUPER_ADMIN keeps the role (409 LAST_SUPER_ADMIN)")
        void lastSuperAdmin() {
            Employee other = employee(4L, RoleType.SUPER_ADMIN);
            given(other);
            RbacTestSupport.authenticate(superAdmin);
            when(employeeRepository.countByRolesName(RoleType.SUPER_ADMIN)).thenReturn(1L);

            assertThatThrownBy(() -> roleService.removeRoleFromEmployee(4L, id(RoleType.SUPER_ADMIN)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(RbacAdministrationGuard.LAST_SUPER_ADMIN);

            when(employeeRepository.countByRolesName(RoleType.SUPER_ADMIN)).thenReturn(2L);
            roleService.removeRoleFromEmployee(4L, id(RoleType.SUPER_ADMIN));
            assertThat(other.getRoles()).isEmpty();
        }

        @Test
        @DisplayName("SUPER_ADMIN cannot remove their own SUPER_ADMIN role (403 SELF_MODIFICATION_FORBIDDEN)")
        void superAdminSelf() {
            given(superAdmin);
            RbacTestSupport.authenticate(superAdmin);

            assertForbidden(() -> roleService.removeRoleFromEmployee(1L, id(RoleType.SUPER_ADMIN)),
                    RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
        }
    }
}
