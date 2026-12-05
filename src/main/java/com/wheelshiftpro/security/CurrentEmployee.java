package com.wheelshiftpro.security;

import com.wheelshiftpro.exception.SessionExpiredException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Objects;
import java.util.Optional;

/**
 * Static helpers for the authenticated employee of the current request.
 */
public final class CurrentEmployee {

    private CurrentEmployee() {
    }

    public static Optional<EmployeeUserDetails> get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails principal) {
            return Optional.of(principal);
        }
        return Optional.empty();
    }

    /**
     * @throws SessionExpiredException (401) when no employee is authenticated
     */
    public static EmployeeUserDetails require() {
        return get().orElseThrow(() -> new SessionExpiredException("No authenticated employee for this request"));
    }

    public static Long requireId() {
        return require().getId();
    }

    /** @return true when the current employee has {@code authority} (a permission code or {@code ROLE_x}) */
    public static boolean hasAuthority(String authority) {
        return get().map(p -> p.getAuthorities().stream()
                        .anyMatch(a -> authority.equals(a.getAuthority())))
                .orElse(false);
    }

    /**
     * Allows the call when the current employee holds {@code permission} (e.g. {@code notifications:admin}),
     * or when the target is an employee principal whose id equals the current employee's id.
     *
     * @param permission       the permission that allows acting on anyone's resources
     * @param targetIsEmployee whether the target principal/recipient type is EMPLOYEE
     * @param targetId         the target principal/recipient id
     * @throws AccessDeniedException (403) otherwise
     */
    public static void assertSelfOr(String permission, boolean targetIsEmployee, Long targetId) {
        EmployeeUserDetails principal = require();
        if (hasAuthority(permission)) {
            return;
        }
        if (!targetIsEmployee || !Objects.equals(principal.getId(), targetId)) {
            throw new AccessDeniedException("You can only access your own resources");
        }
    }
}
