package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.ResourceACLRepository;
import com.wheelshiftpro.service.AuditService;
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
 * Regression tests for the RBAC ACL fixes: ordered (not alphabetical) access levels, plural permission
 * names, and the empty-role-list placeholder in ACL queries.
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
}
