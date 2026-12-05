package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.wheelshiftpro.security.RbacTestSupport.employee;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RbacAdministrationGuardTest {

    @Mock EmployeeRepository employeeRepository;
    RbacAdministrationGuard guard;

    private final Employee superAdmin = employee(1L, RoleType.SUPER_ADMIN);
    private final Employee admin = employee(2L, RoleType.ADMIN);
    private final Employee sales = employee(3L, RoleType.SALES);

    @BeforeEach
    void setUp() {
        guard = new RbacAdministrationGuard(employeeRepository);
    }

    @AfterEach
    void tearDown() {
        RbacTestSupport.clear();
    }

    private static void assertCode(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOf(ForbiddenException.class)
                .extracting(e -> ((ForbiddenException) e).getErrorCode()).isEqualTo(code);
    }

    @Test
    @DisplayName("nobody changes their own access — not even SUPER_ADMIN")
    void selfModification() {
        RbacTestSupport.authenticate(admin);
        assertCode(() -> guard.assertMayModify(admin, "roles"), RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
        RbacTestSupport.authenticate(superAdmin);
        assertCode(() -> guard.assertMayModify(superAdmin, "roles"), RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
    }

    @Test
    @DisplayName("only SUPER_ADMIN changes a SUPER_ADMIN's access")
    void superAdminProtected() {
        RbacTestSupport.authenticate(admin);
        assertCode(() -> guard.assertMayModify(superAdmin, "data scopes"), RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
        assertThatCode(() -> guard.assertMayModify(sales, "data scopes")).doesNotThrowAnyException();

        RbacTestSupport.authenticate(employee(4L, RoleType.SUPER_ADMIN));
        assertThatCode(() -> guard.assertMayModify(superAdmin, "data scopes")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("only SUPER_ADMIN assigns or removes SUPER_ADMIN and ADMIN")
    void privilegedRoles() {
        RbacTestSupport.authenticate(admin);
        assertCode(() -> guard.assertMayManageRole(RoleType.SUPER_ADMIN), RbacAdministrationGuard.PRIVILEGED_ROLE_FORBIDDEN);
        assertCode(() -> guard.assertMayManageRole(RoleType.ADMIN), RbacAdministrationGuard.PRIVILEGED_ROLE_FORBIDDEN);
        assertThatCode(() -> guard.assertMayManageRole(RoleType.SALES)).doesNotThrowAnyException();

        RbacTestSupport.authenticate(superAdmin);
        assertThatCode(() -> guard.assertMayManageRole(RoleType.SUPER_ADMIN)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertMayManageRole(RoleType.ADMIN)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("non-SUPER_ADMIN grants only permissions they hold, never rbac:*")
    void grantRules() {
        // an ADMIN who was given the grant permission by a SUPER_ADMIN
        RbacTestSupport.authenticate(admin, "rbac:permissions:grant");
        assertThatCode(() -> guard.assertMayGrant(PermissionCode.CLIENTS_WRITE)).doesNotThrowAnyException();
        assertCode(() -> guard.assertMayGrant(PermissionCode.TRANSACTIONS_UPDATE), RbacAdministrationGuard.PERMISSION_NOT_HELD);
        assertCode(() -> guard.assertMayGrant(PermissionCode.RBAC_READ), RbacAdministrationGuard.RBAC_PERMISSION_GRANT_FORBIDDEN);
        assertCode(() -> guard.assertMayGrant(PermissionCode.RBAC_PERMISSIONS_GRANT),
                RbacAdministrationGuard.RBAC_PERMISSION_GRANT_FORBIDDEN);

        RbacTestSupport.authenticate(superAdmin);
        assertThatCode(() -> guard.assertMayGrant(PermissionCode.RBAC_PERMISSIONS_GRANT)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertMayGrant(PermissionCode.TRANSACTIONS_DELETE)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the last SUPER_ADMIN keeps the role (409 LAST_SUPER_ADMIN)")
    void lastSuperAdmin() {
        when(employeeRepository.countByRolesName(RoleType.SUPER_ADMIN)).thenReturn(1L);
        assertThatThrownBy(() -> guard.assertNotLastSuperAdmin(superAdmin, RoleType.SUPER_ADMIN))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(RbacAdministrationGuard.LAST_SUPER_ADMIN);

        when(employeeRepository.countByRolesName(RoleType.SUPER_ADMIN)).thenReturn(2L);
        assertThatCode(() -> guard.assertNotLastSuperAdmin(superAdmin, RoleType.SUPER_ADMIN)).doesNotThrowAnyException();
        assertThatCode(() -> guard.assertNotLastSuperAdmin(admin, RoleType.ADMIN)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("without an authenticated employee every write is refused (401)")
    void unauthenticated() {
        assertThatThrownBy(() -> guard.assertMayModify(sales, "roles")).isInstanceOf(SessionExpiredException.class);
    }
}
