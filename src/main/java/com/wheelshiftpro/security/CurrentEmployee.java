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

    private static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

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

    /** @return true when the current employee is SUPER_ADMIN or ADMIN */
    public static boolean isAdmin() {
        return get().map(p -> p.getAuthorities().stream()
                        .anyMatch(a -> ROLE_SUPER_ADMIN.equals(a.getAuthority()) || ROLE_ADMIN.equals(a.getAuthority())))
                .orElse(false);
    }

    /**
     * Allows the call when the current employee is SUPER_ADMIN/ADMIN, or when the target is an
     * employee principal whose id equals the current employee's id.
     *
     * @param targetIsEmployee whether the target principal/recipient type is EMPLOYEE
     * @param targetId         the target principal/recipient id
     * @throws AccessDeniedException (403) otherwise
     */
    public static void assertSelfOrAdmin(boolean targetIsEmployee, Long targetId) {
        EmployeeUserDetails principal = require();
        if (isAdmin()) {
            return;
        }
        if (!targetIsEmployee || !Objects.equals(principal.getId(), targetId)) {
            throw new AccessDeniedException("You can only access your own resources");
        }
    }
}
