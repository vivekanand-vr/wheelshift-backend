package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.request.rbac.ResourceACLRequest;
import com.wheelshiftpro.dto.response.rbac.ResourceACLResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.ResourceACL;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.enums.rbac.SubjectType;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.rbac.ResourceACLRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.wheelshiftpro.security.RbacTestSupport.employee;
import static com.wheelshiftpro.security.RbacTestSupport.role;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ResourceACLServiceImpl Tests")
class ResourceACLServiceImplTest {

    @Mock private ResourceACLRepository aclRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private AuditService auditService;
    @Mock private RoleRepository roleRepository;
    @Mock private CarRepository carRepository;
    @Mock private ClientRepository clientRepository;
    @Mock private InquiryRepository inquiryRepository;
    @Mock private ReservationRepository reservationRepository;
    @Mock private SaleRepository saleRepository;
    @Mock private FinancialTransactionRepository financialTransactionRepository;

    private ResourceACLServiceImpl aclService;

    private final Employee admin = employee(2L, RoleType.ADMIN);

    @BeforeEach
    void setUp() {
        aclService = new ResourceACLServiceImpl(aclRepository, employeeRepository, auditService, roleRepository,
                new RbacAdministrationGuard(employeeRepository), carRepository, clientRepository, inquiryRepository,
                reservationRepository, saleRepository, financialTransactionRepository);
        when(carRepository.existsById(100L)).thenReturn(true);
        when(clientRepository.existsById(1L)).thenReturn(true);
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(employee(5L, RoleType.SALES)));
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee(1L, RoleType.SUPER_ADMIN)));
        when(employeeRepository.findById(2L)).thenReturn(Optional.of(admin));
        for (RoleType t : RoleType.values()) {
            when(roleRepository.findById((long) t.ordinal() + 1)).thenReturn(Optional.of(role(t)));
        }
        when(employeeRepository.getReferenceById(anyLong())).thenAnswer(inv -> employee(inv.getArgument(0)));
        when(aclRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        RbacTestSupport.authenticate(admin);
    }

    @AfterEach
    void clearSecurityContext() {
        RbacTestSupport.clear();
    }

    private ResourceACLRequest buildRequest(SubjectType subjectType, Long subjectId, AccessLevel access) {
        ResourceACLRequest request = new ResourceACLRequest();
        request.setSubjectType(subjectType);
        request.setSubjectId(subjectId);
        request.setAccess(access);
        request.setReason("test reason");
        return request;
    }

    private ResourceACL buildACL(Long id, ResourceType resourceType, Long resourceId,
                                  SubjectType subjectType, Long subjectId, AccessLevel access) {
        return ResourceACL.builder()
                .id(id)
                .resourceType(resourceType)
                .resourceId(resourceId)
                .subjectType(subjectType)
                .subjectId(subjectId)
                .access(access)
                .reason("test reason")
                .grantedBy(1L)
                .build();
    }

    private static void assertForbidden(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOf(ForbiddenException.class)
                .extracting(e -> ((ForbiddenException) e).getErrorCode()).isEqualTo(code);
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("addACL")
    class AddACL {

        @Test
        @DisplayName("adds the grant with grantedBy = the authenticated employee, audited CRITICAL")
        void happyPath() {
            ResourceACLResponse result = aclService.addACL(ResourceType.CAR, 100L,
                    buildRequest(SubjectType.EMPLOYEE, 5L, AccessLevel.READ));

            assertThat(result.getGrantedBy()).isEqualTo(2L);
            assertThat(result.getAccess()).isEqualTo(AccessLevel.READ);
            ArgumentCaptor<Employee> by = ArgumentCaptor.forClass(Employee.class);
            verify(auditService).log(eq(AuditCategory.SYSTEM), any(), eq("CREATE_ACL"), eq(AuditLevel.CRITICAL),
                    by.capture(), anyString());
            assertThat(by.getValue().getId()).isEqualTo(2L);
        }

        @Test
        @DisplayName("identical grant → 409")
        void duplicate() {
            when(aclRepository.findByResourceTypeAndResourceIdAndSubjectTypeAndSubjectIdAndAccess(
                    ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 5L, AccessLevel.READ))
                    .thenReturn(Optional.of(buildACL(1L, ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 5L, AccessLevel.READ)));

            assertThatThrownBy(() -> aclService.addACL(ResourceType.CAR, 100L,
                    buildRequest(SubjectType.EMPLOYEE, 5L, AccessLevel.READ)))
                    .isInstanceOf(DuplicateResourceException.class);
        }

        @Test
        @DisplayName("the record must exist (404) for every resource type")
        void recordMustExist() {
            for (ResourceType type : ResourceType.values()) {
                assertThatThrownBy(() -> aclService.addACL(type, 999L, buildRequest(SubjectType.EMPLOYEE, 5L, AccessLevel.READ)))
                        .as(type.name()).isInstanceOf(ResourceNotFoundException.class);
            }
            verify(aclRepository, never()).save(any());
        }

        @Test
        @DisplayName("the recipient must exist (422 ACL_SUBJECT_NOT_FOUND)")
        void recipientMustExist() {
            assertThatThrownBy(() -> aclService.addACL(ResourceType.CAR, 100L, buildRequest(SubjectType.EMPLOYEE, 77L, AccessLevel.READ)))
                    .isInstanceOf(InvalidRequestException.class)
                    .extracting(e -> ((InvalidRequestException) e).getErrorCode()).isEqualTo(ResourceACLServiceImpl.ACL_SUBJECT_NOT_FOUND);
            assertThatThrownBy(() -> aclService.addACL(ResourceType.CAR, 100L, buildRequest(SubjectType.ROLE, 77L, AccessLevel.READ)))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        @DisplayName("no self-grant: not to yourself, not to a role you hold (403 SELF_MODIFICATION_FORBIDDEN)")
        void noSelfGrant() {
            assertForbidden(() -> aclService.addACL(ResourceType.CAR, 100L, buildRequest(SubjectType.EMPLOYEE, 2L, AccessLevel.WRITE)),
                    RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
            long adminRoleId = RoleType.ADMIN.ordinal() + 1;
            assertForbidden(() -> aclService.addACL(ResourceType.CAR, 100L, buildRequest(SubjectType.ROLE, adminRoleId, AccessLevel.WRITE)),
                    RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
        }

        @Test
        @DisplayName("ADMIN cannot grant to a SUPER_ADMIN or the SUPER_ADMIN role (403 SUPER_ADMIN_PROTECTED)")
        void superAdminProtected() {
            assertForbidden(() -> aclService.addACL(ResourceType.CAR, 100L, buildRequest(SubjectType.EMPLOYEE, 1L, AccessLevel.READ)),
                    RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
            long saRoleId = RoleType.SUPER_ADMIN.ordinal() + 1;
            assertForbidden(() -> aclService.addACL(ResourceType.CAR, 100L, buildRequest(SubjectType.ROLE, saRoleId, AccessLevel.READ)),
                    RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
        }

        @Test
        @DisplayName("grant to another role is fine")
        void otherRole() {
            long salesRoleId = RoleType.SALES.ordinal() + 1;
            assertThat(aclService.addACL(ResourceType.CLIENT, 1L, buildRequest(SubjectType.ROLE, salesRoleId, AccessLevel.WRITE)))
                    .isNotNull();
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("removeACL")
    class RemoveACL {

        @Test
        @DisplayName("removes the grant and audits CRITICAL")
        void happyPath() {
            when(aclRepository.findById(20L)).thenReturn(Optional.of(buildACL(20L, ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 5L, AccessLevel.READ)));

            aclService.removeACL(20L);

            verify(aclRepository).delete(any(ResourceACL.class));
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(20L), eq("DELETE_ACL"), eq(AuditLevel.CRITICAL), any(), anyString());
        }

        @Test
        @DisplayName("unknown grant → 404")
        void notFound() {
            assertThatThrownBy(() -> aclService.removeACL(99L)).isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("not your own grant, not a SUPER_ADMIN's")
        void guarded() {
            when(aclRepository.findById(21L)).thenReturn(Optional.of(buildACL(21L, ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 2L, AccessLevel.READ)));
            when(aclRepository.findById(22L)).thenReturn(Optional.of(buildACL(22L, ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 1L, AccessLevel.READ)));

            assertForbidden(() -> aclService.removeACL(21L), RbacAdministrationGuard.SELF_MODIFICATION_FORBIDDEN);
            assertForbidden(() -> aclService.removeACL(22L), RbacAdministrationGuard.SUPER_ADMIN_PROTECTED);
            verify(aclRepository, never()).delete(any());
        }

        @Test
        @DisplayName("a grant whose recipient no longer exists can still be removed")
        void orphan() {
            when(aclRepository.findById(23L)).thenReturn(Optional.of(buildACL(23L, ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 404L, AccessLevel.READ)));

            aclService.removeACL(23L);

            verify(aclRepository).delete(any(ResourceACL.class));
        }
    }

    @Nested
    @DisplayName("getACLByResource")
    class GetACLByResource {

        @Test
        @DisplayName("should return all ACL entries for a resource")
        void happyPath() {
            ResourceACL acl1 = buildACL(1L, ResourceType.CAR, 100L, SubjectType.EMPLOYEE, 5L, AccessLevel.READ);
            ResourceACL acl2 = buildACL(2L, ResourceType.CAR, 100L, SubjectType.ROLE, 3L, AccessLevel.WRITE);

            when(aclRepository.findByResourceTypeAndResourceId(ResourceType.CAR, 100L))
                    .thenReturn(List.of(acl1, acl2));

            List<ResourceACLResponse> result = aclService.getACLByResource(ResourceType.CAR, 100L);

            assertThat(result).hasSize(2);
        }

        @Test
        @DisplayName("should return empty list when no ACL entries exist")
        void emptyList() {
            when(aclRepository.findByResourceTypeAndResourceId(ResourceType.SALE, 999L))
                    .thenReturn(Collections.emptyList());

            assertThat(aclService.getACLByResource(ResourceType.SALE, 999L)).isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("hasACLAccess")
    class HasACLAccess {

        @Test
        @DisplayName("should return true when employee has required ACL access")
        void hasAccess() {
            Role role = Role.builder().id(3L).name(RoleType.SALES).isSystem(false)
                    .permissions(new HashSet<>()).employees(new HashSet<>()).build();
            Employee employee = new Employee();
            employee.setId(1L);
            employee.setRoles(new HashSet<>(Set.of(role)));

            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(aclRepository.hasAccess(eq(ResourceType.CAR), eq(100L), eq(1L), any(), eq(AccessLevel.atLeast(AccessLevel.READ))))
                    .thenReturn(true);

            assertThat(aclService.hasACLAccess(ResourceType.CAR, 100L, 1L, AccessLevel.READ)).isTrue();
        }

        @Test
        @DisplayName("should return false when employee has no ACL access")
        void noAccess() {
            Employee employee = new Employee();
            employee.setId(1L);
            employee.setRoles(new HashSet<>());

            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(aclRepository.hasAccess(any(), any(), any(), any(), any())).thenReturn(false);

            assertThat(aclService.hasACLAccess(ResourceType.CAR, 100L, 1L, AccessLevel.ADMIN)).isFalse();
        }

        @Test
        @DisplayName("should throw ResourceNotFoundException when employee not found")
        void employeeNotFound_throws() {
            when(employeeRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> aclService.hasACLAccess(ResourceType.CAR, 100L, 99L, AccessLevel.READ))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    // -------------------------------------------------------------------------
    @Nested
    @DisplayName("removeAllACLForResource")
    class RemoveAllACLForResource {

        @Test
        @DisplayName("should delete all ACL entries for resource and log CRITICAL audit")
        void happyPath() {
            aclService.removeAllACLForResource(ResourceType.CAR, 100L);

            verify(aclRepository).deleteByResourceTypeAndResourceId(ResourceType.CAR, 100L);
            verify(auditService).log(eq(AuditCategory.SYSTEM), eq(100L), eq("DELETE_ALL_ACL"),
                    eq(AuditLevel.CRITICAL), any(), any());
        }

        @Test
        @DisplayName("audit level must be CRITICAL")
        void auditLevelCritical() {
            aclService.removeAllACLForResource(ResourceType.SALE, 50L);

            verify(auditService).log(any(), any(), any(), eq(AuditLevel.CRITICAL), any(), any());
        }
    }
}
