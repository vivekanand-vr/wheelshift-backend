package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.rbac.ResourceACLRepository;
import com.wheelshiftpro.service.AuthorizationService;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.impl.AuthorizationServiceImpl;
import com.wheelshiftpro.service.rbac.DataScopeService;
import com.wheelshiftpro.service.rbac.PermissionService;
import com.wheelshiftpro.service.rbac.ResourceACLService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression tests for the RBAC helper bugs: alphabetical ACL comparison, singular permission names,
 * AND-instead-of-OR semantics, ignored data-scope EXCLUDE entries, and the no-op assignment check.
 */
class AuthorizationFixesTest {

    private static Employee employee(long id, RoleType... roles) {
        Employee e = new Employee();
        e.setId(id);
        Set<Role> set = new HashSet<>();
        long roleId = 1;
        for (RoleType r : roles) {
            set.add(Role.builder().id(roleId++).name(r).isSystem(true)
                    .permissions(new HashSet<>()).employees(new HashSet<>()).build());
        }
        e.setRoles(set);
        return e;
    }

    @Test
    @DisplayName("AccessLevel is ordered READ < WRITE < ADMIN, not alphabetically")
    void accessLevelOrdering() {
        assertThat(AccessLevel.atLeast(AccessLevel.READ)).containsExactly(AccessLevel.READ, AccessLevel.WRITE, AccessLevel.ADMIN);
        assertThat(AccessLevel.atLeast(AccessLevel.WRITE)).containsExactly(AccessLevel.WRITE, AccessLevel.ADMIN);
        assertThat(AccessLevel.atLeast(AccessLevel.ADMIN)).containsExactly(AccessLevel.ADMIN);
        assertThat(AccessLevel.ADMIN.satisfies(AccessLevel.READ)).isTrue();
        assertThat(AccessLevel.READ.satisfies(AccessLevel.WRITE)).isFalse();
    }

    @Test
    @DisplayName("ResourceType maps to the seeded plural permission names")
    void permissionNames() {
        assertThat(ResourceType.CAR.permission("write")).isEqualTo("cars:write");
        assertThat(ResourceType.INQUIRY.permission("read")).isEqualTo("inquiries:read");
        assertThat(ResourceType.TRANSACTION.permission("delete")).isEqualTo("transactions:delete");
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("ResourceACLService.hasACLAccess")
    class AclAccess {

        @Mock ResourceACLRepository aclRepository;
        @Mock EmployeeRepository employeeRepository;
        @Mock AuditService auditService;
        @InjectMocks ResourceACLServiceImpl service;

        @Test
        @DisplayName("passes every level that satisfies the requirement (an ADMIN grant satisfies READ)")
        @SuppressWarnings("unchecked")
        void passesSatisfyingLevels() {
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee(1L, RoleType.SALES)));
            when(aclRepository.hasAccess(any(), anyLong(), anyLong(), any(), any())).thenReturn(true);

            service.hasACLAccess(ResourceType.CAR, 5L, 1L, AccessLevel.WRITE);

            ArgumentCaptor<Collection<AccessLevel>> levels = ArgumentCaptor.forClass(Collection.class);
            verify(aclRepository).hasAccess(eq(ResourceType.CAR), eq(5L), eq(1L), any(), levels.capture());
            assertThat(levels.getValue()).containsExactlyInAnyOrder(AccessLevel.WRITE, AccessLevel.ADMIN);
        }

        @Test
        @DisplayName("an employee without roles queries with a placeholder id (IN () is invalid SQL)")
        @SuppressWarnings("unchecked")
        void noRolesUsesPlaceholder() {
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee(1L)));
            when(aclRepository.hasAccess(any(), anyLong(), anyLong(), any(), any())).thenReturn(false);

            service.hasACLAccess(ResourceType.CAR, 5L, 1L, AccessLevel.READ);

            ArgumentCaptor<List<Long>> roleIds = ArgumentCaptor.forClass(List.class);
            verify(aclRepository).hasAccess(any(), anyLong(), anyLong(), roleIds.capture(), any());
            assertThat(roleIds.getValue()).containsExactly(-1L);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("AuthorizationHelperService resource checks")
    class Helper {

        @Mock AuthorizationService authService;
        @Mock PermissionService permissionService;
        @Mock DataScopeService dataScopeService;
        @Mock ResourceACLService aclService;
        @Mock EmployeeRepository employeeRepository;
        @Mock InquiryRepository inquiryRepository;
        @Mock SaleRepository saleRepository;
        @InjectMocks AuthorizationHelperServiceImpl helper;

        @Test
        @DisplayName("read: the plural permission alone is enough (cars:read), no ACL needed")
        void readByPermission() {
            when(authService.hasResourceAccess(1L, ResourceType.CAR, 5L, AccessLevel.READ)).thenReturn(false);
            when(authService.hasPermission(1L, "cars:read")).thenReturn(true);

            assertThat(helper.canReadResource(1L, ResourceType.CAR, 5L)).isTrue();
        }

        @Test
        @DisplayName("read: an ACL grant alone is enough")
        void readByAcl() {
            when(authService.hasResourceAccess(1L, ResourceType.INQUIRY, 5L, AccessLevel.READ)).thenReturn(true);

            assertThat(helper.canReadResource(1L, ResourceType.INQUIRY, 5L)).isTrue();
            verify(authService, never()).hasPermission(anyLong(), any());
        }

        @Test
        @DisplayName("read: neither permission nor ACL → denied")
        void readDenied() {
            assertThat(helper.canReadResource(1L, ResourceType.SALE, 5L)).isFalse();
            verify(authService).hasPermission(1L, "sales:read");
        }

        @Test
        @DisplayName("write: WRITE ACL or <resource>:write; delete: ADMIN ACL or <resource>:delete")
        void writeAndDelete() {
            when(authService.hasPermission(1L, "reservations:write")).thenReturn(true);
            assertThat(helper.canWriteResource(1L, ResourceType.RESERVATION, 9L)).isTrue();

            when(authService.hasResourceAccess(1L, ResourceType.RESERVATION, 9L, AccessLevel.ADMIN)).thenReturn(true);
            assertThat(helper.canDeleteResource(1L, ResourceType.RESERVATION, 9L)).isTrue();
        }

        @Test
        @DisplayName("assignment access: an inquiry is assigned to the employee, or it is not")
        void assignmentInquiry() {
            Employee me = employee(7L, RoleType.SALES);
            Inquiry mine = new Inquiry();
            mine.setAssignedEmployee(me);
            Inquiry theirs = new Inquiry();
            theirs.setAssignedEmployee(employee(8L, RoleType.SALES));
            when(inquiryRepository.findById(1L)).thenReturn(Optional.of(mine));
            when(inquiryRepository.findById(2L)).thenReturn(Optional.of(theirs));
            when(inquiryRepository.findById(3L)).thenReturn(Optional.of(new Inquiry()));

            assertThat(helper.hasAssignmentAccess(7L, ResourceType.INQUIRY, 1L)).isTrue();
            assertThat(helper.hasAssignmentAccess(7L, ResourceType.INQUIRY, 2L)).isFalse();
            assertThat(helper.hasAssignmentAccess(7L, ResourceType.INQUIRY, 3L)).isFalse();
        }

        @Test
        @DisplayName("assignment access: a sale is handled by an employee; other types have no assignment")
        void assignmentSaleAndOthers() {
            Sale sale = new Sale();
            sale.setEmployee(employee(7L, RoleType.SALES));
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));

            assertThat(helper.hasAssignmentAccess(7L, ResourceType.SALE, 1L)).isTrue();
            assertThat(helper.hasAssignmentAccess(8L, ResourceType.SALE, 1L)).isFalse();
            assertThat(helper.hasAssignmentAccess(7L, ResourceType.CAR, 1L)).isFalse();
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("AuthorizationService location / department scopes")
    class Scopes {

        @Mock EmployeeRepository employeeRepository;
        @Mock PermissionService permissionService;
        @Mock DataScopeService dataScopeService;
        @Mock ResourceACLService aclService;
        @InjectMocks AuthorizationServiceImpl service;

        private void asEmployee(RoleType role) {
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee(1L, role)));
        }

        @Test
        @DisplayName("no scopes → unrestricted")
        void noScopes() {
            asEmployee(RoleType.STORE_MANAGER);
            when(dataScopeService.getScopeValues(1L, ScopeType.LOCATION, ScopeEffect.EXCLUDE)).thenReturn(Set.of());
            when(dataScopeService.getScopeValues(1L, ScopeType.LOCATION, ScopeEffect.INCLUDE)).thenReturn(Set.of());

            assertThat(service.hasLocationAccess(1L, "9")).isTrue();
        }

        @Test
        @DisplayName("INCLUDE limits to the listed locations")
        void includeLimits() {
            asEmployee(RoleType.STORE_MANAGER);
            when(dataScopeService.getScopeValues(1L, ScopeType.LOCATION, ScopeEffect.EXCLUDE)).thenReturn(Set.of());
            when(dataScopeService.getScopeValues(1L, ScopeType.LOCATION, ScopeEffect.INCLUDE)).thenReturn(Set.of("3", "4"));

            assertThat(service.hasLocationAccess(1L, "3")).isTrue();
            assertThat(service.hasLocationAccess(1L, "9")).isFalse();
        }

        @Test
        @DisplayName("EXCLUDE is honoured, and wins over INCLUDE")
        void excludeWins() {
            asEmployee(RoleType.STORE_MANAGER);
            when(dataScopeService.getScopeValues(1L, ScopeType.LOCATION, ScopeEffect.EXCLUDE)).thenReturn(Set.of("3"));
            when(dataScopeService.getScopeValues(1L, ScopeType.LOCATION, ScopeEffect.INCLUDE)).thenReturn(Set.of("3", "4"));

            assertThat(service.hasLocationAccess(1L, "3")).isFalse();
            assertThat(service.hasLocationAccess(1L, "4")).isTrue();
        }

        @Test
        @DisplayName("EXCLUDE alone bars only that value")
        void excludeAlone() {
            asEmployee(RoleType.SALES);
            when(dataScopeService.getScopeValues(1L, ScopeType.DEPARTMENT, ScopeEffect.EXCLUDE)).thenReturn(Set.of("Finance"));
            when(dataScopeService.getScopeValues(1L, ScopeType.DEPARTMENT, ScopeEffect.INCLUDE)).thenReturn(Set.of());

            assertThat(service.hasDepartmentAccess(1L, "Finance")).isFalse();
            assertThat(service.hasDepartmentAccess(1L, "Sales")).isTrue();
        }

        @Test
        @DisplayName("SUPER_ADMIN is never restricted")
        void superAdminBypass() {
            asEmployee(RoleType.SUPER_ADMIN);

            assertThat(service.hasLocationAccess(1L, "9")).isTrue();
            assertThat(service.hasDepartmentAccess(1L, "Finance")).isTrue();
            verify(dataScopeService, never()).getScopeValues(anyLong(), any(), any());
        }
    }
}
