package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.rbac.DataScopeService;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ResourceACLService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataScopeFilter")
class DataScopeFilterImplTest {

    @Mock DataScopeService dataScopeService;
    @Mock ResourceACLService aclService;
    @InjectMocks DataScopeFilterImpl filter;

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(long id, RoleType role) {
        Employee e = Employee.builder()
                .email("e" + id + "@wheelshift.com").passwordHash("x").status(EmployeeStatus.ACTIVE)
                .roles(new HashSet<>(Set.of(Role.builder().name(role).build()))).build();
        e.setId(id);
        EmployeeUserDetails details = new EmployeeUserDetails(e);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    private void scopes(long id, ScopeType type, Set<String> includes, Set<String> excludes) {
        when(dataScopeService.getScopeValues(id, type, ScopeEffect.INCLUDE)).thenReturn(includes);
        org.mockito.Mockito.lenient().when(dataScopeService.getScopeValues(id, type, ScopeEffect.EXCLUDE)).thenReturn(excludes);
    }

    @Test
    @DisplayName("no authenticated employee (schedulers, internal calls) → unrestricted, no lookups")
    void unauthenticatedUnrestricted() {
        assertThat(filter.locationRestriction()).isEmpty();
        assertThat(filter.assignmentRestriction()).isEmpty();
        verifyNoInteractions(dataScopeService);
    }

    @Test
    @DisplayName("SUPER_ADMIN is never restricted")
    void superAdminUnrestricted() {
        authenticateAs(1, RoleType.SUPER_ADMIN);

        assertThat(filter.locationRestriction()).isEmpty();
        assertThat(filter.assignmentRestriction()).isEmpty();
        verifyNoInteractions(dataScopeService);
    }

    @Test
    @DisplayName("an employee without scopes is unrestricted")
    void noScopesUnrestricted() {
        authenticateAs(2, RoleType.STORE_MANAGER);
        scopes(2, ScopeType.LOCATION, Set.of(), Set.of());

        assertThat(filter.locationRestriction()).isEmpty();
    }

    @Test
    @DisplayName("LOCATION INCLUDE/EXCLUDE values become a LocationScope")
    void locationScope() {
        authenticateAs(2, RoleType.STORE_MANAGER);
        scopes(2, ScopeType.LOCATION, Set.of("3", " 4 "), Set.of("9"));

        LocationScope scope = filter.locationRestriction().orElseThrow();

        assertThat(scope.includes()).containsExactlyInAnyOrder(3L, 4L);
        assertThat(scope.excludes()).containsExactly(9L);
        assertThat(scope.allows(3L)).isTrue();
        assertThat(scope.allows(5L)).isFalse();
        assertThat(scope.allows(9L)).isFalse();
        assertThat(scope.allows(null)).isFalse(); // has an include restriction → unlocated records hidden
    }

    @Test
    @DisplayName("INCLUDE values that are not location IDs restrict to nothing instead of opening access")
    void unparseableIncludesFailClosed() {
        authenticateAs(2, RoleType.STORE_MANAGER);
        scopes(2, ScopeType.LOCATION, Set.of("main yard"), Set.of());

        LocationScope scope = filter.locationRestriction().orElseThrow();

        assertThat(scope.allows(1L)).isFalse();
        assertThat(scope.allows(3L)).isFalse();
    }

    @Test
    @DisplayName("ASSIGNMENT INCLUDE limits the employee to records assigned to them")
    void assignmentRestriction() {
        authenticateAs(7, RoleType.SALES);
        scopes(7, ScopeType.ASSIGNMENT, Set.of("OWN"), Set.of());

        assertThat(filter.assignmentRestriction()).contains(7L);
    }

    @Test
    @DisplayName("location check: inside scope passes, outside is 403 DATA_SCOPE_DENIED")
    void assertLocation() {
        authenticateAs(2, RoleType.STORE_MANAGER);
        scopes(2, ScopeType.LOCATION, Set.of("3"), Set.of());

        assertThatCode(() -> filter.assertLocationAllowed(3L, ResourceType.CAR, 10L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> filter.assertLocationAllowed(5L, null, null))
                .isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "DATA_SCOPE_DENIED");
    }

    @Test
    @DisplayName("a record-level READ grant overrides the data scope for that record")
    void aclOverridesScope() {
        authenticateAs(2, RoleType.STORE_MANAGER);
        scopes(2, ScopeType.LOCATION, Set.of("3"), Set.of());
        when(aclService.hasACLAccess(ResourceType.CAR, 10L, 2L, AccessLevel.READ)).thenReturn(true);
        when(aclService.hasACLAccess(ResourceType.CAR, 11L, 2L, AccessLevel.READ)).thenReturn(false);

        assertThatCode(() -> filter.assertLocationAllowed(5L, ResourceType.CAR, 10L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> filter.assertLocationAllowed(5L, ResourceType.CAR, 11L))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("assignment check: own record passes, someone else's or an unassigned one is denied")
    void assertAssignment() {
        authenticateAs(7, RoleType.SALES);
        scopes(7, ScopeType.ASSIGNMENT, Set.of("OWN"), Set.of());

        assertThatCode(() -> filter.assertAssignedToCurrentEmployee(7L, ResourceType.INQUIRY, 1L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> filter.assertAssignedToCurrentEmployee(8L, null, null))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> filter.assertAssignedToCurrentEmployee(null, null, null))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("unrestricted employees pass every check without touching the ACL service")
    void unrestrictedPasses() {
        authenticateAs(2, RoleType.ADMIN);
        scopes(2, ScopeType.LOCATION, Set.of(), Set.of());
        scopes(2, ScopeType.ASSIGNMENT, Set.of(), Set.of());

        assertThatCode(() -> filter.assertLocationAllowed(99L, ResourceType.CAR, 1L)).doesNotThrowAnyException();
        assertThatCode(() -> filter.assertAssignedToCurrentEmployee(5L, ResourceType.INQUIRY, 1L)).doesNotThrowAnyException();
        org.mockito.Mockito.verify(aclService, never()).hasACLAccess(any(), any(), any(), any());
    }

    @Test
    @DisplayName("restriction() combines LOCATION, ASSIGNMENT and DEPARTMENT; empty when nothing restricts")
    void combinedRestriction() {
        authenticateAs(7, RoleType.SALES);
        scopes(7, ScopeType.LOCATION, Set.of("3"), Set.of());
        scopes(7, ScopeType.ASSIGNMENT, Set.of("OWN"), Set.of());
        scopes(7, ScopeType.DEPARTMENT, Set.of("Sales"), Set.of("hr"));

        com.wheelshiftpro.service.rbac.ScopeContext scope = filter.restriction().orElseThrow();

        assertThat(scope.location().includes()).containsExactly(3L);
        assertThat(scope.assignee()).isEqualTo(7L);
        assertThat(scope.departments().includes()).containsExactly("sales");
        assertThat(scope.departments().excludes()).containsExactly("hr");
    }

    @Test
    @DisplayName("an employee without scopes is unrestricted; check() then never evaluates the predicate")
    void noScopes() {
        authenticateAs(7, RoleType.SALES);
        org.mockito.Mockito.lenient().when(dataScopeService.getScopeValues(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(Set.of());

        assertThat(filter.restriction()).isEmpty();
        filter.check(scope -> { throw new AssertionError("must not be evaluated"); }, null, null);
    }

    @Test
    @DisplayName("check(): out of scope is DATA_SCOPE_DENIED unless an ACL grants READ on the record")
    void checkHonoursAcl() {
        authenticateAs(7, RoleType.SALES);
        scopes(7, ScopeType.LOCATION, Set.of("3"), Set.of());
        org.mockito.Mockito.lenient().when(dataScopeService.getScopeValues(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq(ScopeType.ASSIGNMENT), org.mockito.ArgumentMatchers.any())).thenReturn(Set.of());
        org.mockito.Mockito.lenient().when(dataScopeService.getScopeValues(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq(ScopeType.DEPARTMENT), org.mockito.ArgumentMatchers.any())).thenReturn(Set.of());
        when(aclService.hasACLAccess(ResourceType.SALE, 1L, 7L, AccessLevel.READ)).thenReturn(true);

        filter.check(scope -> scope.allowsLocation(4L), ResourceType.SALE, 1L);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> filter.check(scope -> scope.allowsLocation(4L), ResourceType.SALE, 2L))
                .hasFieldOrPropertyWithValue("errorCode", "DATA_SCOPE_DENIED");
    }
}
