package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.wheelshiftpro.dto.request.rbac.DataScopeRequest;
import com.wheelshiftpro.dto.response.rbac.DataScopeResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.EmployeeDataScope;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.EmployeeDataScopeRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("DataScopeServiceImpl Tests")
class DataScopeServiceImplTest {

    @Mock private EmployeeDataScopeRepository dataScopeRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private AuditService auditService;
    @Mock private NotificationEventHelper notificationEventHelper;
    @Mock private StorageLocationRepository storageLocationRepository;
    @Spy private RbacAdministrationGuard guard = new RbacAdministrationGuard(null);

    @InjectMocks private DataScopeServiceImpl dataScopeService;

    @BeforeEach
    void authenticateAdmin() {
        setUpAuthenticatedEmployee(42L);
        when(storageLocationRepository.existsById(anyLong())).thenReturn(true);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void setUpAuthenticatedEmployee(Long employeeId) {
        Employee e = RbacTestSupport.employee(employeeId, RoleType.ADMIN);
        RbacTestSupport.authenticate(e);
        when(employeeRepository.getReferenceById(employeeId)).thenReturn(e);
    }

    private Employee buildEmployee(Long id) {
        Employee emp = new Employee();
        emp.setId(id);
        return emp;
    }

    private EmployeeDataScope buildScope(Long id, Employee employee, ScopeType type,
                                         String value, ScopeEffect effect) {
        return EmployeeDataScope.builder()
                .id(id)
                .employee(employee)
                .scopeType(type)
                .scopeValue(value)
                .effect(effect)
                .build();
    }

    private DataScopeRequest buildRequest(ScopeType type, String value, ScopeEffect effect) {
        DataScopeRequest request = new DataScopeRequest();
        request.setScopeType(type);
        request.setScopeValue(value);
        request.setEffect(effect);
        return request;
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("addScopeToEmployee")
    class AddScopeToEmployee {

        @Test
        @DisplayName("should add scope, dispatch notification, and log CRITICAL audit")
        void happyPath() {
            Employee employee = buildEmployee(1L);
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                    1L, ScopeType.LOCATION, "3")).thenReturn(null);

            EmployeeDataScope saved = buildScope(10L, employee, ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            when(dataScopeRepository.save(any(EmployeeDataScope.class))).thenReturn(saved);

            DataScopeRequest request = buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            DataScopeResponse result = dataScopeService.addScopeToEmployee(1L, request);

            assertThat(result).isNotNull();
            assertThat(result.getScopeType()).isEqualTo(ScopeType.LOCATION);
            assertThat(result.getScopeValue()).isEqualTo("3");

            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(10L), eq("CREATE_DATA_SCOPE"),
                    eq(AuditLevel.CRITICAL), any(), any());
            verify(notificationEventHelper).notifyEmployee(eq(1L),
                    eq(NotificationEventType.DATA_SCOPE_CHANGED), any(), eq(10L), any());
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when employee not found")
        void employeeNotFound_throws() {
            when(employeeRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(99L,
                    buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Employee");

            verifyNoInteractions(auditService);
            verifyNoInteractions(notificationEventHelper);
        }

        @Test
        @DisplayName("should throw DuplicateResourceException when scope already exists")
        void duplicateScope_throws() {
            Employee employee = buildEmployee(1L);
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));

            EmployeeDataScope existing = buildScope(5L, employee, ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                    1L, ScopeType.LOCATION, "3")).thenReturn(existing);

            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(1L,
                    buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE)))
                    .isInstanceOf(DuplicateResourceException.class);

            verify(dataScopeRepository, never()).save(any());
            verifyNoInteractions(auditService);
        }

        @Test
        @DisplayName("audit level must be CRITICAL")
        void auditLevelCritical() {
            Employee employee = buildEmployee(1L);
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(any(), any(), any())).thenReturn(null);
            when(dataScopeRepository.save(any())).thenReturn(buildScope(1L, employee, ScopeType.LOCATION, "3", ScopeEffect.INCLUDE));

            dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE));

            verify(auditService).log(any(), any(), any(), eq(AuditLevel.CRITICAL), any(), any());
        }

        @Test
        @DisplayName("audit performedBy is populated when authenticated")
        void auditFieldPopulatedWhenAuthenticated() {
            setUpAuthenticatedEmployee(42L);

            Employee employee = buildEmployee(1L);
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(any(), any(), any())).thenReturn(null);
            when(dataScopeRepository.save(any())).thenReturn(buildScope(1L, employee, ScopeType.DEPARTMENT, "HR", ScopeEffect.INCLUDE));

            dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.DEPARTMENT, "HR", ScopeEffect.INCLUDE));

            ArgumentCaptor<Employee> empCaptor = ArgumentCaptor.forClass(Employee.class);
            verify(auditService).log(any(), any(), any(), any(), empCaptor.capture(), any());
            assertThat(empCaptor.getValue()).isNotNull();
            assertThat(empCaptor.getValue().getId()).isEqualTo(42L);
        }

        @Test
        @DisplayName("unauthenticated → 401, nothing saved")
        void unauthenticated() {
            SecurityContextHolder.clearContext();
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(buildEmployee(1L)));

            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE)))
                    .isInstanceOf(SessionExpiredException.class);
            verify(dataScopeRepository, never()).save(any());
        }

        private void invalid(ScopeType type, String value) {
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(buildEmployee(1L)));
            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(1L, buildRequest(type, value, ScopeEffect.INCLUDE)))
                    .as(type + "=" + value)
                    .isInstanceOf(InvalidRequestException.class)
                    .extracting(e -> ((InvalidRequestException) e).getErrorCode())
                    .isEqualTo(DataScopeServiceImpl.INVALID_SCOPE_VALUE);
        }

        @Test
        @DisplayName("LOCATION must be the id of an existing storage location (422 INVALID_SCOPE_VALUE)")
        void locationValidated() {
            when(storageLocationRepository.existsById(404L)).thenReturn(false);
            invalid(ScopeType.LOCATION, "LOC-01");
            invalid(ScopeType.LOCATION, "404");
            invalid(ScopeType.LOCATION, "-3");
            verify(dataScopeRepository, never()).save(any());
        }

        @Test
        @DisplayName("ASSIGNMENT accepts only OWN (any case, stored as OWN)")
        void assignmentValidated() {
            invalid(ScopeType.ASSIGNMENT, "ALL");
            when(dataScopeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            DataScopeResponse r = dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.ASSIGNMENT, " own ", ScopeEffect.INCLUDE));

            assertThat(r.getScopeValue()).isEqualTo("OWN");
        }

        @Test
        @DisplayName("DEPARTMENT is trimmed; LOCATION is stored as the canonical id")
        void normalised() {
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(buildEmployee(1L)));
            when(dataScopeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            assertThat(dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.DEPARTMENT, "  Sales ", ScopeEffect.INCLUDE))
                    .getScopeValue()).isEqualTo("Sales");
            assertThat(dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.LOCATION, " 007", ScopeEffect.INCLUDE))
                    .getScopeValue()).isEqualTo("7");
        }

        @Test
        @DisplayName("duplicate check uses the normalised value")
        void duplicateNormalised() {
            Employee employee = buildEmployee(1L);
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(1L, ScopeType.DEPARTMENT, "Sales"))
                    .thenReturn(buildScope(5L, employee, ScopeType.DEPARTMENT, "Sales", ScopeEffect.INCLUDE));

            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.DEPARTMENT, " Sales ", ScopeEffect.EXCLUDE)))
                    .isInstanceOf(DuplicateResourceException.class);
        }

        @Test
        @DisplayName("not your own scopes; a SUPER_ADMIN's only as SUPER_ADMIN (403)")
        void guarded() {
            when(employeeRepository.findById(42L)).thenReturn(Optional.of(RbacTestSupport.employee(42L, RoleType.ADMIN)));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(RbacTestSupport.employee(1L, RoleType.SUPER_ADMIN)));

            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(42L, buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE)))
                    .isInstanceOf(ForbiddenException.class)
                    .extracting(e -> ((ForbiddenException) e).getErrorCode())
                    .isEqualTo(RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
            assertThatThrownBy(() -> dataScopeService.addScopeToEmployee(1L, buildRequest(ScopeType.LOCATION, "3", ScopeEffect.INCLUDE)))
                    .isInstanceOf(ForbiddenException.class)
                    .extracting(e -> ((ForbiddenException) e).getErrorCode())
                    .isEqualTo(RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
            verify(dataScopeRepository, never()).save(any());
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("updateScope")
    class UpdateScope {

        @Test
        @DisplayName("should update scope effect and log CRITICAL audit")
        void happyPath() {
            Employee employee = buildEmployee(1L);
            EmployeeDataScope scope = buildScope(5L, employee, ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findById(5L)).thenReturn(Optional.of(scope));
            when(dataScopeRepository.save(scope)).thenReturn(scope);

            DataScopeRequest request = buildRequest(ScopeType.LOCATION, "3", ScopeEffect.EXCLUDE);
            request.setDescription("updated");

            DataScopeResponse result = dataScopeService.updateScope(5L, request);

            assertThat(result).isNotNull();
            assertThat(scope.getEffect()).isEqualTo(ScopeEffect.EXCLUDE);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("UPDATE_DATA_SCOPE"),
                    eq(AuditLevel.CRITICAL), any(), any());
        }

        @Test
        @DisplayName("type and value cannot change (422 SCOPE_TYPE_VALUE_IMMUTABLE)")
        void immutable() {
            EmployeeDataScope scope = buildScope(5L, buildEmployee(1L), ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findById(5L)).thenReturn(Optional.of(scope));

            assertThatThrownBy(() -> dataScopeService.updateScope(5L, buildRequest(ScopeType.LOCATION, "4", ScopeEffect.EXCLUDE)))
                    .isInstanceOf(InvalidRequestException.class)
                    .extracting(e -> ((InvalidRequestException) e).getErrorCode())
                    .isEqualTo(DataScopeServiceImpl.SCOPE_TYPE_VALUE_IMMUTABLE);
            assertThat(scope.getEffect()).isEqualTo(ScopeEffect.INCLUDE);
        }

        @Test
        @DisplayName("not your own scope (403)")
        void self() {
            EmployeeDataScope scope = buildScope(5L, buildEmployee(42L), ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findById(5L)).thenReturn(Optional.of(scope));

            assertThatThrownBy(() -> dataScopeService.updateScope(5L, buildRequest(ScopeType.LOCATION, "3", ScopeEffect.EXCLUDE)))
                    .isInstanceOf(ForbiddenException.class);
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when scope not found")
        void notFound_throws() {
            when(dataScopeRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> dataScopeService.updateScope(99L, buildRequest(ScopeType.LOCATION, "X", ScopeEffect.INCLUDE)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("EmployeeDataScope");
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("removeScopeFromEmployee")
    class RemoveScopeFromEmployee {

        @Test
        @DisplayName("should remove scope and log CRITICAL audit")
        void happyPath() {
            Employee employee = buildEmployee(1L);
            EmployeeDataScope scope = buildScope(5L, employee, ScopeType.LOCATION, "LOC-01", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findById(5L)).thenReturn(Optional.of(scope));

            dataScopeService.removeScopeFromEmployee(5L);

            verify(dataScopeRepository).delete(scope);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(5L), eq("DELETE_DATA_SCOPE"),
                    eq(AuditLevel.CRITICAL), any(), any());
        }

        @Test
        @DisplayName("ADMIN cannot remove a SUPER_ADMIN's scope (403 SUPER_ADMIN_PROTECTED)")
        void superAdminProtected() {
            EmployeeDataScope scope = buildScope(5L, RbacTestSupport.employee(1L, RoleType.SUPER_ADMIN),
                    ScopeType.LOCATION, "3", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findById(5L)).thenReturn(Optional.of(scope));

            assertThatThrownBy(() -> dataScopeService.removeScopeFromEmployee(5L)).isInstanceOf(ForbiddenException.class);
            verify(dataScopeRepository, never()).delete(any());
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when scope not found")
        void notFound_throws() {
            when(dataScopeRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> dataScopeService.removeScopeFromEmployee(99L))
                    .isInstanceOf(ResourceNotFoundException.class);

            verifyNoInteractions(auditService);
        }

        @Test
        @DisplayName("audit level must be CRITICAL for delete")
        void auditLevelCritical() {
            Employee employee = buildEmployee(1L);
            EmployeeDataScope scope = buildScope(5L, employee, ScopeType.LOCATION, "LOC", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findById(5L)).thenReturn(Optional.of(scope));

            dataScopeService.removeScopeFromEmployee(5L);

            verify(auditService).log(any(), any(), any(), eq(AuditLevel.CRITICAL), any(), any());
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("hasScope")
    class HasScope {

        @Test
        @DisplayName("should return true when INCLUDE scope exists")
        void hasScopeInclude() {
            Employee employee = buildEmployee(1L);
            EmployeeDataScope scope = buildScope(1L, employee, ScopeType.LOCATION, "LOC-01", ScopeEffect.INCLUDE);
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                    1L, ScopeType.LOCATION, "LOC-01")).thenReturn(scope);

            assertThat(dataScopeService.hasScope(1L, ScopeType.LOCATION, "LOC-01")).isTrue();
        }

        @Test
        @DisplayName("should return false when EXCLUDE scope exists")
        void hasScopeExclude() {
            Employee employee = buildEmployee(1L);
            EmployeeDataScope scope = buildScope(1L, employee, ScopeType.LOCATION, "LOC-01", ScopeEffect.EXCLUDE);
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                    1L, ScopeType.LOCATION, "LOC-01")).thenReturn(scope);

            assertThat(dataScopeService.hasScope(1L, ScopeType.LOCATION, "LOC-01")).isFalse();
        }

        @Test
        @DisplayName("should return false when no scope exists")
        void noScope() {
            when(dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                    1L, ScopeType.LOCATION, "LOC-99")).thenReturn(null);

            assertThat(dataScopeService.hasScope(1L, ScopeType.LOCATION, "LOC-99")).isFalse();
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("getLocationScopes")
    class GetLocationScopes {

        @Test
        @DisplayName("should return only INCLUDE location scope values")
        void returnsIncludedLocationScopeValues() {
            Employee employee = buildEmployee(1L);
            EmployeeDataScope includeScope = buildScope(1L, employee, ScopeType.LOCATION, "LOC-01", ScopeEffect.INCLUDE);
            EmployeeDataScope excludeScope = buildScope(2L, employee, ScopeType.LOCATION, "LOC-02", ScopeEffect.EXCLUDE);

            when(dataScopeRepository.findByEmployeeIdAndScopeType(1L, ScopeType.LOCATION))
                    .thenReturn(List.of(includeScope, excludeScope));

            Set<String> result = dataScopeService.getLocationScopes(1L);

            assertThat(result).containsExactly("LOC-01");
        }

        @Test
        @DisplayName("should return empty set when no location scopes exist")
        void emptyWhenNoScopes() {
            when(dataScopeRepository.findByEmployeeIdAndScopeType(1L, ScopeType.LOCATION))
                    .thenReturn(Collections.emptyList());

            assertThat(dataScopeService.getLocationScopes(1L)).isEmpty();
        }
    }
}
