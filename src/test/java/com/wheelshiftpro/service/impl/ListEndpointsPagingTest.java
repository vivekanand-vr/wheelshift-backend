package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.CarInspectionRequest;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarInspection;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.mapper.CarInspectionMapper;
import com.wheelshiftpro.mapper.CarMapper;
import com.wheelshiftpro.mapper.EmployeeMapper;
import com.wheelshiftpro.mapper.EventMapper;
import com.wheelshiftpro.repository.CarInspectionRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.testsupport.SpecProbe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Issues 023 and 026: list endpoints page and count in the database (correct totals for any page, an empty page
 * past the end instead of 400), honour their filters, and the stub endpoints return real data.
 */
@DisplayName("List endpoints: paging, filters, former stubs")
class ListEndpointsPagingTest {

    /** A page the repository would return for page 1 (size 10) of 25 rows. */
    private static <T> Page<T> secondPageOf25(List<T> content, Pageable pageable) {
        return new PageImpl<>(content, pageable, 25);
    }

    @SuppressWarnings("unchecked")
    private static <T> ArgumentCaptor<Specification<T>> specCaptor() {
        return ArgumentCaptor.forClass(Specification.class);
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("events: date range, today, upcoming")
    class Events {

        @Mock EventRepository eventRepository;
        @Mock EventMapper eventMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks EventServiceImpl service;

        private void repositoryPages() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
            when(eventRepository.findAll(any(Specification.class), any(Pageable.class)))
                    .thenAnswer(inv -> secondPageOf25(List.of(new Event()), inv.getArgument(1)));
        }

        private void assertDbPaged(PageResponse<?> page) {
            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            ArgumentCaptor<Specification<Event>> spec = specCaptor();
            verify(eventRepository).findAll(spec.capture(), pageable.capture());
            assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
            assertThat(page.getTotalElements()).isEqualTo(25);
            assertThat(page.getTotalPages()).isEqualTo(3);
            assertThat(SpecProbe.run(spec.getValue(), Event.class).paths).contains("startTime");
        }

        @Test
        @DisplayName("date range pages in the database")
        void dateRange() {
            repositoryPages();
            assertDbPaged(service.getEventsByDateRange(LocalDateTime.now(), LocalDateTime.now().plusDays(7), 1, 10));
        }

        @Test
        @DisplayName("today pages in the database")
        void today() {
            repositoryPages();
            assertDbPaged(service.getTodayEvents(1, 10));
        }

        @Test
        @DisplayName("upcoming pages in the database (totals are not the size of one page)")
        void upcoming() {
            repositoryPages();
            assertDbPaged(service.getUpcomingEvents(1, 10));
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("employees: search filters and by role")
    class Employees {

        @Mock EmployeeRepository employeeRepository;
        @Mock EmployeeMapper employeeMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks EmployeeServiceImpl service;

        @Test
        @DisplayName("search honours name, RBAC role and status")
        void searchFilters() {
            when(dataScopeFilter.departmentRestriction()).thenReturn(Optional.empty());
            when(employeeRepository.lookup(any(), any(), any(), any(Pageable.class))).thenReturn(Page.empty());

            service.searchEmployees(" rohan ", RoleType.SALES, EmployeeStatus.ACTIVE, 0, 20);

            verify(employeeRepository).lookup(eq("rohan"), eq(EmployeeStatus.ACTIVE), eq(RoleType.SALES), any(Pageable.class));
        }

        @Test
        @DisplayName("by role filters on the RBAC role and pages in the database")
        void byRole() {
            when(dataScopeFilter.departmentRestriction()).thenReturn(Optional.empty());
            when(employeeRepository.lookup(isNull(), isNull(), eq(RoleType.INSPECTOR), any(Pageable.class)))
                    .thenAnswer(inv -> secondPageOf25(List.of(new Employee()), inv.getArgument(3)));

            PageResponse<?> page = service.getEmployeesByRole(RoleType.INSPECTOR, 1, 10);

            assertThat(page.getTotalElements()).isEqualTo(25);
            assertThat(page.getPageNumber()).isEqualTo(1);
        }

        @Test
        @DisplayName("a page past the end is empty, never an error (department-scoped path)")
        void pastTheEnd() {
            when(dataScopeFilter.departmentRestriction()).thenReturn(Optional.of(
                    new com.wheelshiftpro.service.rbac.DepartmentScope(java.util.Set.of("Sales"), java.util.Set.of())));
            Employee sales = new Employee();
            sales.setId(5L);
            sales.setDepartment("Sales");
            when(employeeRepository.lookup(any(), any(), any(), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(sales)));

            PageResponse<?> page = service.getEmployeesByRole(RoleType.SALES, 3, 10);

            assertThat(page.getTotalElements()).isEqualTo(1);
            assertThat(page.getContent()).isNullOrEmpty();
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("car inspections: by employee and requiring inspection")
    class CarInspections {

        @Mock CarInspectionRepository carInspectionRepository;
        @Mock CarInspectionMapper carInspectionMapper;
        @Mock CarRepository carRepository;
        @Mock EmployeeRepository employeeRepository;
        @Mock AuditService auditService;
        @Mock DataScopeFilter dataScopeFilter;
        @Mock CarMapper carMapper;
        @Mock com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;
        @InjectMocks CarInspectionServiceImpl service;

        @AfterEach
        void clear() {
            SecurityContextHolder.clearContext();
        }

        @Test
        @DisplayName("by employee queries the inspector link (no longer always empty)")
        void byEmployee() {
            when(employeeRepository.existsById(7L)).thenReturn(true);
            when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
            when(carInspectionRepository.findAll(any(Specification.class), any(Pageable.class)))
                    .thenAnswer(inv -> secondPageOf25(List.of(new CarInspection()), inv.getArgument(1)));

            PageResponse<?> page = service.getInspectionsByEmployeeId(7L, 1, 10);

            ArgumentCaptor<Specification<CarInspection>> spec = specCaptor();
            verify(carInspectionRepository).findAll(spec.capture(), any(Pageable.class));
            assertThat(SpecProbe.run(spec.getValue(), CarInspection.class).paths).contains("inspector.id");
            assertThat(page.getTotalElements()).isEqualTo(25);
        }

        @Test
        @DisplayName("create links the recording employee as inspector and defaults the name")
        void createSetsInspector() {
            Employee me = new Employee();
            me.setId(9L);
            me.setName("Ines Inspector");
            EmployeeUserDetails principal = mock(EmployeeUserDetails.class);
            when(principal.getId()).thenReturn(9L);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList()));
            when(employeeRepository.findById(9L)).thenReturn(Optional.of(me));
            CarInspectionRequest request = CarInspectionRequest.builder().carId(1L)
                    .inspectionDate(LocalDate.now()).build();
            CarInspection entity = new CarInspection();
            when(carRepository.existsById(1L)).thenReturn(true);
            when(carInspectionMapper.toEntity(request)).thenReturn(entity);
            when(carInspectionRepository.save(entity)).thenReturn(entity);

            service.createInspection(request);

            assertThat(entity.getInspector()).isSameAs(me);
            assertThat(entity.getInspectorName()).isEqualTo("Ines Inspector");
        }

        @Test
        @DisplayName("a failed inspection notifies the active store managers (issue 027)")
        void failedNotifies() {
            CarInspectionRequest request = CarInspectionRequest.builder().carId(1L)
                    .inspectionDate(LocalDate.now()).build();
            CarInspection entity = new CarInspection();
            entity.setId(3L);
            entity.setInspectionPass(false);
            Employee sm = new Employee();
            sm.setId(20L);
            when(carRepository.existsById(1L)).thenReturn(true);
            when(carInspectionMapper.toEntity(request)).thenReturn(entity);
            when(carInspectionRepository.save(entity)).thenReturn(entity);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE))
                    .thenReturn(List.of(sm));

            service.createInspection(request);

            verify(notificationEventHelper).notifyAfterCommit(eq(List.of(20L)),
                    eq(com.wheelshiftpro.enums.notifications.NotificationEventType.INSPECTION_FAILED),
                    eq("CarInspection"), eq(3L), any());
        }

        @Test
        @DisplayName("requiring inspection: unsold cars with no recent inspection, paged in the database (issue 026)")
        void requiringInspection() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
            when(carRepository.findAll(any(Specification.class), any(Pageable.class)))
                    .thenAnswer(inv -> secondPageOf25(List.of(new Car()), inv.getArgument(1)));

            PageResponse<?> page = service.getCarsRequiringInspection(365, 1, 10);

            ArgumentCaptor<Specification<Car>> spec = specCaptor();
            verify(carRepository).findAll(spec.capture(), any(Pageable.class));
            assertThat(SpecProbe.run(spec.getValue(), Car.class).paths).contains("status");
            assertThat(page.getTotalElements()).isEqualTo(25);
            assertThat(page.getTotalPages()).isEqualTo(3);
        }
    }
}
