package com.wheelshiftpro.security;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashSet;
import java.util.Set;

/**
 * Builds employees and authenticated principals the way production does (authorities from
 * {@link RolePermissions} plus catalog custom grants), for RBAC tests.
 */
public final class RbacTestSupport {

    private RbacTestSupport() {
    }

    /** A role entity with id = ordinal + 1 (the seeded ids follow the enum order). */
    public static Role role(RoleType type) {
        return Role.builder().id((long) type.ordinal() + 1).name(type).isSystem(true)
                .permissions(new HashSet<>()).employees(new HashSet<>()).build();
    }

    public static Employee employee(long id, RoleType... roles) {
        Employee e = Employee.builder().email("e" + id + "@wheelshift.com").passwordHash("x")
                .name("Employee " + id).status(EmployeeStatus.ACTIVE).roles(new HashSet<>()).build();
        e.setId(id);
        for (RoleType r : roles) {
            e.getRoles().add(role(r));
        }
        return e;
    }

    public static EmployeeUserDetails principal(Employee employee, String... customPermissions) {
        return new EmployeeUserDetails(employee, Set.of(customPermissions));
    }

    /** Puts {@code employee} (with optional custom grants) into the security context and returns the principal. */
    public static EmployeeUserDetails authenticate(Employee employee, String... customPermissions) {
        EmployeeUserDetails principal = principal(employee, customPermissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return principal;
    }

    public static void clear() {
        SecurityContextHolder.clearContext();
    }
}
