package com.wheelshiftpro.security;

import com.wheelshiftpro.entity.Employee;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Custom UserDetails implementation for Employee authentication
 */
@Getter
public class EmployeeUserDetails implements UserDetails {

    private final Long id;
    private final String email;
    private final String password;
    private final boolean enabled;
    private final Set<GrantedAuthority> authorities;

    public EmployeeUserDetails(Employee employee) {
        this(employee, Set.of());
    }

    /**
     * @param customPermissionNames permissions granted to this employee directly (outside their roles);
     *                              added as authorities so {@code hasAuthority('x:y')} honours them
     */
    public EmployeeUserDetails(Employee employee, Set<String> customPermissionNames) {
        this.id = employee.getId();
        this.email = employee.getEmail();
        this.password = employee.getPasswordHash();
        this.enabled = employee.getStatus().name().equals("ACTIVE");

        // Build authorities from roles and permissions
        this.authorities = new HashSet<>();

        // Add roles as authorities (with ROLE_ prefix for Spring Security)
        employee.getRoles().forEach(role -> {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role.getName().name()));

            // Add permissions from each role
            role.getPermissions().forEach(permission ->
                    authorities.add(new SimpleGrantedAuthority(permission.getName()))
            );
        });

        // Custom permissions granted directly to the employee
        customPermissionNames.forEach(name -> authorities.add(new SimpleGrantedAuthority(name)));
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
