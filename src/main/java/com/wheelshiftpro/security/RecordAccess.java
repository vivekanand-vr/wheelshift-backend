package com.wheelshiftpro.security;

import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.AuthorizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Record-level (ACL) checks for use inside {@code @PreAuthorize}:
 *
 * <pre>{@code
 * @PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "') or @recordAccess.canWrite('CAR', #id)")
 * }</pre>
 *
 * An ACL grant adds access to <i>one record</i> for an employee whose permissions do not already allow it:
 * {@code READ} allows reading, {@code WRITE} and {@code ADMIN} allow updating. SUPER_ADMIN always passes.
 */
@Component("recordAccess")
@RequiredArgsConstructor
public class RecordAccess {

    private final AuthorizationService authorizationService;

    public boolean canRead(String resourceType, Long resourceId) {
        return granted(resourceType, resourceId, AccessLevel.READ);
    }

    public boolean canWrite(String resourceType, Long resourceId) {
        return granted(resourceType, resourceId, AccessLevel.WRITE);
    }

    private boolean granted(String resourceType, Long resourceId, AccessLevel level) {
        if (resourceId == null) {
            return false;
        }
        return CurrentEmployee.get()
                .map(me -> authorizationService.hasResourceAccess(
                        me.getId(), ResourceType.valueOf(resourceType), resourceId, level))
                .orElse(false);
    }
}
