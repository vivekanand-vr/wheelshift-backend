package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.mapper.ClientMapper;
import com.wheelshiftpro.mapper.EmployeeMapper;
import com.wheelshiftpro.mapper.EventMapper;
import com.wheelshiftpro.mapper.FinancialTransactionMapper;
import com.wheelshiftpro.mapper.SaleMapper;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.DepartmentScope;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ScopeContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static com.wheelshiftpro.service.impl.DataScopeEnforcementTest.enforce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * By-id guards and scoped list paths of the modules scoped in this change (sales, ledger, clients, events,
 * employees), plus the pure scope objects. The specifications themselves run against a database in
 * {@link ScopeSpecificationsJpaTest}.
 */
@DisplayName("Data scopes in every module")
class DataScopeEverywhereTest {

    private static final ScopeContext NORTH_ONLY = new ScopeContext(new LocationScope(Set.of(1L), Set.of()), null, null);

    private static StorageLocation location(long id) {
        StorageLocation location = new StorageLocation();
        location.setId(id);
        return location;
    }

    private static Car carAt(long locationId) {
        Car car = new Car();
        car.setId(10L);
        car.setStorageLocation(location(locationId));
        return car;
    }

    private static Employee employee(long id, String department) {
        Employee employee = new Employee();
        employee.setId(id);
        employee.setDepartment(department);
        return employee;
    }

    @Nested
    @DisplayName("scope objects")
    class ScopeObjects {

        @Test
        @DisplayName("department names are case- and space-insensitive and EXCLUDE wins")
        void departmentScope() {
            DepartmentScope scope = new DepartmentScope(Set.of(" Sales", "finance"), Set.of("FINANCE"));

            assertThat(scope.allows("sales ")).isTrue();
            assertThat(scope.allows("Finance")).isFalse();
            assertThat(scope.allows(null)).isFalse();
            assertThat(new DepartmentScope(Set.of(), Set.of("hr")).allows(null)).isTrue();
        }

        @Test
        @DisplayName("records tied to no vehicle are not location-bound; owners must match assignee and department")
        void scopeContext() {
            ScopeContext scope = new ScopeContext(new LocationScope(Set.of(1L), Set.of()), 5L,
                    new DepartmentScope(Set.of("sales"), Set.of()));

            assertThat(scope.allowsVehicle(null, null)).isTrue();
            assertThat(scope.allowsVehicle(carAt(1L), null)).isTrue();
            assertThat(scope.allowsVehicle(carAt(2L), null)).isFalse();
            assertThat(scope.allowsVehicle(new Car(), null)).isFalse();
            assertThat(scope.allowsOwner(employee(5L, "Sales"))).isTrue();
            assertThat(scope.allowsOwner(employee(5L, "HR"))).isFalse();
            assertThat(scope.allowsOwner(employee(6L, "Sales"))).isFalse();
            assertThat(scope.allowsOwner(null)).isFalse();
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("sales")
    class Sales {

        @Mock SaleRepository saleRepository;
        @Mock SaleMapper saleMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks SaleServiceImpl service;

        @Test
        @DisplayName("a sale of a vehicle at another location is denied by id")
        void byIdDenied() {
            Sale sale = Sale.builder().car(carAt(2L)).employee(employee(5L, "Sales")).build();
            sale.setId(3L);
            when(saleRepository.findById(3L)).thenReturn(Optional.of(sale));
            enforce(dataScopeFilter, NORTH_ONLY);

            assertThatThrownBy(() -> service.getSaleById(3L)).isInstanceOf(ForbiddenException.class);
            verify(saleMapper, never()).toResponse(any());
        }

        @Test
        @DisplayName("a scoped employee's totals are summed from the sales they can see")
        @SuppressWarnings("unchecked")
        void totalsScoped() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(NORTH_ONLY));
            when(saleRepository.findAll(any(Specification.class))).thenReturn(java.util.List.of(
                    Sale.builder().salePrice(new BigDecimal("100")).build(),
                    Sale.builder().salePrice(new BigDecimal("50")).build()));

            assertThat(service.calculateTotalRevenue(java.time.LocalDateTime.MIN, java.time.LocalDateTime.MAX))
                    .isEqualByComparingTo("150");
            verify(saleRepository, never()).calculateTotalRevenue(any(), any());
        }

        @Test
        @DisplayName("restricted lists go through the scoped specification query")
        @SuppressWarnings("unchecked")
        void listScoped() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(NORTH_ONLY));
            when(saleRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

            service.getAllSales(0, 20);

            verify(saleRepository, never()).findAll(any(Pageable.class));
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("financial transactions")
    class Ledger {

        @Mock FinancialTransactionRepository financialTransactionRepository;
        @Mock FinancialTransactionMapper financialTransactionMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks FinancialTransactionServiceImpl service;

        @Test
        @DisplayName("a ledger row for a motorcycle at another location is denied; one with no vehicle is not")
        void byId() {
            Motorcycle motorcycle = new Motorcycle();
            motorcycle.setStorageLocation(location(2L));
            FinancialTransaction bikeRow = FinancialTransaction.builder().motorcycle(motorcycle).build();
            bikeRow.setId(1L);
            FinancialTransaction generalRow = FinancialTransaction.builder().build();
            generalRow.setId(2L);
            when(financialTransactionRepository.findById(1L)).thenReturn(Optional.of(bikeRow));
            when(financialTransactionRepository.findById(2L)).thenReturn(Optional.of(generalRow));
            enforce(dataScopeFilter, NORTH_ONLY);

            assertThatThrownBy(() -> service.getTransactionById(1L)).isInstanceOf(ForbiddenException.class);
            service.getTransactionById(2L);
            verify(financialTransactionMapper).toResponse(generalRow);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("clients")
    class Clients {

        @Mock ClientRepository clientRepository;
        @Mock ClientMapper clientMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks ClientServiceImpl service;

        @Test
        @DisplayName("a client that is not one of the employee's clients is denied by id")
        @SuppressWarnings("unchecked")
        void byIdDenied() {
            Client client = new Client();
            client.setId(4L);
            when(clientRepository.findById(4L)).thenReturn(Optional.of(client));
            when(clientRepository.exists(any(Specification.class))).thenReturn(false);
            enforce(dataScopeFilter, new ScopeContext(null, 5L, null));

            assertThatThrownBy(() -> service.getClientById(4L)).isInstanceOf(ForbiddenException.class);
        }

        @Test
        @DisplayName("restricted statistics count only the employee's clients")
        @SuppressWarnings("unchecked")
        void statisticsScoped() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(new ScopeContext(null, 5L, null)));
            when(clientRepository.count(any(Specification.class))).thenReturn(3L, 2L);

            var stats = service.getClientStatistics();

            assertThat(stats.getTotalClients()).isEqualTo(3L);
            assertThat(stats.getActiveClients()).isEqualTo(2L);
            verify(clientRepository, never()).count();
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("events")
    class Events {

        @Mock EventRepository eventRepository;
        @Mock EventMapper eventMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks EventServiceImpl service;

        @Test
        @DisplayName("under ASSIGNMENT scope an event the employee does not attend is denied")
        void byIdDenied() {
            Event event = Event.builder().attendees(new HashSet<>(Set.of(employee(6L, "Sales")))).build();
            event.setId(9L);
            when(eventRepository.findById(9L)).thenReturn(Optional.of(event));
            enforce(dataScopeFilter, new ScopeContext(null, 5L, null));

            assertThatThrownBy(() -> service.getEventById(9L)).isInstanceOf(ForbiddenException.class);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("employees")
    class Employees {

        @Mock EmployeeRepository employeeRepository;
        @Mock EmployeeMapper employeeMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks EmployeeServiceImpl service;

        @Test
        @DisplayName("DEPARTMENT scope hides employees of other departments by id")
        void byIdDenied() {
            when(employeeRepository.findById(6L)).thenReturn(Optional.of(employee(6L, "Finance")));
            enforce(dataScopeFilter, new ScopeContext(null, null, new DepartmentScope(Set.of("sales"), Set.of())));

            assertThatThrownBy(() -> service.getEmployeeById(6L)).isInstanceOf(ForbiddenException.class);
        }

        @Test
        @DisplayName("restricted directory lists are filtered and re-paged")
        @SuppressWarnings("unchecked")
        void directoryFiltered() {
            when(dataScopeFilter.departmentRestriction())
                    .thenReturn(Optional.of(new DepartmentScope(Set.of("sales"), Set.of())));
            when(employeeRepository.findAll(any(Pageable.class))).thenReturn(new org.springframework.data.domain.PageImpl<>(
                    java.util.List.of(employee(1L, "Sales"), employee(2L, "Finance"), employee(3L, "sales"))));

            var page = service.getAllEmployees(null, 0, 1);

            assertThat(page.getTotalElements()).isEqualTo(2L);
            verify(employeeMapper).toResponseList(org.mockito.ArgumentMatchers.argThat(list -> list.size() == 1));
        }
    }
}
