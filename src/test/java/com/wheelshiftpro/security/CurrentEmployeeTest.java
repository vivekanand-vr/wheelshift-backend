package com.wheelshiftpro.security;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.SessionExpiredException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentEmployeeTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(long id, RoleType role) {
        Employee e = Employee.builder()
                .email("e" + id + "@wheelshift.com")
                .passwordHash("x")
                .status(EmployeeStatus.ACTIVE)
                .roles(new HashSet<>(Set.of(Role.builder().name(role).build())))
                .build();
        e.setId(id);
        EmployeeUserDetails details = new EmployeeUserDetails(e);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    @Test
    @DisplayName("employee may access their own resources")
    void selfAllowed() {
        authenticateAs(7L, RoleType.SALES);

        assertThatCode(() -> CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, true, 7L)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("employee may not access another employee's resources")
    void otherEmployeeDenied() {
        authenticateAs(7L, RoleType.SALES);

        assertThatThrownBy(() -> CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, true, 8L))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("non-employee target (e.g. ROLE, CLIENT) with a matching id is still denied")
    void nonEmployeeTargetDenied() {
        authenticateAs(7L, RoleType.INSPECTOR);

        assertThatThrownBy(() -> CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, false, 7L))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("holders of notifications:admin (ADMIN, SUPER_ADMIN) may access any target")
    void adminsAllowed() {
        authenticateAs(1L, RoleType.ADMIN);
        assertThatCode(() -> CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, false, 99L)).doesNotThrowAnyException();

        authenticateAs(2L, RoleType.SUPER_ADMIN);
        assertThatCode(() -> CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, true, 99L)).doesNotThrowAnyException();
        assertThat(CurrentEmployee.hasAuthority(Perm.NOTIFICATIONS_ADMIN)).isTrue();
    }

    @Test
    @DisplayName("a custom grant of the permission also allows any target")
    void customGrantAllowed() {
        Employee e = RbacTestSupport.employee(9L, RoleType.SALES);
        RbacTestSupport.authenticate(e, Perm.NOTIFICATIONS_ADMIN);

        assertThatCode(() -> CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, true, 99L)).doesNotThrowAnyException();
        assertThat(CurrentEmployee.hasAuthority("ROLE_SALES")).isTrue();
        assertThat(CurrentEmployee.hasAuthority("ROLE_ADMIN")).isFalse();
    }

    @Test
    @DisplayName("no authentication → SessionExpiredException (401)")
    void unauthenticated() {
        assertThat(CurrentEmployee.get()).isEmpty();
        assertThatThrownBy(CurrentEmployee::requireId).isInstanceOf(SessionExpiredException.class);
    }
}
