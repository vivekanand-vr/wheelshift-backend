package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.DataScopeService;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ResourceACLService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class DataScopeFilterImpl implements DataScopeFilter {

    static final String DENIED_CODE = "DATA_SCOPE_DENIED";
    static final String DENIED_MESSAGE = "This record is outside your data scope";

    /** Matches no real ID; used so a scope that cannot be parsed restricts to nothing instead of opening up. */
    private static final Long NO_LOCATION = -1L;

    private final DataScopeService dataScopeService;
    private final ResourceACLService aclService;

    @Override
    public Optional<LocationScope> locationRestriction() {
        Optional<EmployeeUserDetails> me = CurrentEmployee.get();
        if (me.isEmpty() || isSuperAdmin(me.get())) {
            return Optional.empty();
        }
        Long employeeId = me.get().getId();
        Set<String> rawIncludes = dataScopeService.getScopeValues(employeeId, ScopeType.LOCATION, ScopeEffect.INCLUDE);
        Set<String> rawExcludes = dataScopeService.getScopeValues(employeeId, ScopeType.LOCATION, ScopeEffect.EXCLUDE);

        Set<Long> includes = parseIds(rawIncludes);
        if (!rawIncludes.isEmpty() && includes.isEmpty()) {
            log.warn("Employee {} has LOCATION INCLUDE scopes without a valid location ID; restricting to nothing", employeeId);
            includes = Set.of(NO_LOCATION);
        }
        LocationScope scope = new LocationScope(includes, parseIds(rawExcludes));
        return scope.isRestricted() ? Optional.of(scope) : Optional.empty();
    }

    @Override
    public Optional<Long> assignmentRestriction() {
        Optional<EmployeeUserDetails> me = CurrentEmployee.get();
        if (me.isEmpty() || isSuperAdmin(me.get())) {
            return Optional.empty();
        }
        Long employeeId = me.get().getId();
        boolean restricted = !dataScopeService
                .getScopeValues(employeeId, ScopeType.ASSIGNMENT, ScopeEffect.INCLUDE).isEmpty();
        return restricted ? Optional.of(employeeId) : Optional.empty();
    }

    @Override
    public void assertLocationAllowed(Long locationId, ResourceType resourceType, Long resourceId) {
        Optional<LocationScope> scope = locationRestriction();
        if (scope.isEmpty() || scope.get().allows(locationId)) {
            return;
        }
        denyUnlessAclGrantsRead(resourceType, resourceId);
    }

    @Override
    public void assertAssignedToCurrentEmployee(Long assignedEmployeeId, ResourceType resourceType, Long resourceId) {
        Optional<Long> me = assignmentRestriction();
        if (me.isEmpty() || Objects.equals(me.get(), assignedEmployeeId)) {
            return;
        }
        denyUnlessAclGrantsRead(resourceType, resourceId);
    }

    private void denyUnlessAclGrantsRead(ResourceType resourceType, Long resourceId) {
        if (resourceType != null && resourceId != null
                && aclService.hasACLAccess(resourceType, resourceId, CurrentEmployee.requireId(), AccessLevel.READ)) {
            return; // an explicit per-record grant overrides the data scope
        }
        throw new ForbiddenException(DENIED_MESSAGE, DENIED_CODE);
    }

    private static boolean isSuperAdmin(EmployeeUserDetails principal) {
        return principal.getAuthorities().stream().anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static Set<Long> parseIds(Set<String> values) {
        Set<Long> ids = new HashSet<>();
        for (String value : values) {
            try {
                ids.add(Long.valueOf(value.trim()));
            } catch (NumberFormatException ignored) {
                // not a location ID; handled by the caller
            }
        }
        return ids;
    }
}
