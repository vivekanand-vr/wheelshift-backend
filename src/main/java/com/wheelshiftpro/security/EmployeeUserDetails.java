package com.wheelshiftpro.security;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.rbac.RoleType;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * The authenticated employee. Authorities are, for every role the employee holds, {@code ROLE_<role>} and
 * the role's permissions from {@link RolePermissions} (the code matrix, not the database), plus the
 * employee's custom grants that are in the permission catalog. {@code @PreAuthorize("hasAuthority('x:y')")}
 * checks against this set; it is rebuilt on every request, so role and grant changes apply immediately.
 */
@Getter
public class EmployeeUserDetails implements UserDetails {

    private final Long id;
    private final String email;
    private final String password;
    private final boolean enabled;
    /** The employee's current token version; a JWT whose {@code ver} claim differs is revoked. */
    private final int tokenVersion;
    private final Set<GrantedAuthority> authorities;

    public EmployeeUserDetails(Employee employee) {
        this(employee, Set.of());
    }

    /**
     * @param customPermissionNames permissions granted to this employee directly (outside their roles);
     *                              added as authorities so {@code hasAuthority('x:y')} honours them. Codes that
     *                              are not in the catalog are ignored.
     */
    public EmployeeUserDetails(Employee employee, Set<String> customPermissionNames) {
        this.id = employee.getId();
        this.email = employee.getEmail();
        this.password = employee.getPasswordHash();
        this.enabled = employee.getStatus().name().equals("ACTIVE");
        this.tokenVersion = employee.getTokenVersion();

        this.authorities = new HashSet<>();
        Set<RoleType> roles = EnumSet.noneOf(RoleType.class);
        employee.getRoles().forEach(role -> {
            // ROLE_ prefix for hasRole(...) and the SUPER_ADMIN checks of the data-scope and ACL layers
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role.getName().name()));
            roles.add(role.getName());
        });
        RolePermissions.effective(roles, customPermissionNames)
                .forEach(code -> authorities.add(new SimpleGrantedAuthority(code)));
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
