package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.entity.Task;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.mapper.CarMapper;
import com.wheelshiftpro.mapper.InquiryMapper;
import com.wheelshiftpro.mapper.MotorcycleMapper;
import com.wheelshiftpro.mapper.TaskMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.TaskRepository;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.service.rbac.LocationScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Data scopes are applied inside the services: restricted employees get specification-based queries,
 * unrestricted ones keep the original repository calls, and by-id reads/writes are guarded.
 */
@DisplayName("Data scope enforcement")
class DataScopeEnforcementTest {

    private static final LocationScope SCOPE_3 = new LocationScope(Set.of(3L), Set.of());

    private static StorageLocation location(long id) {
        StorageLocation l = new StorageLocation();
        l.setId(id);
        return l;
    }

    private static ForbiddenException denied() {
        return new ForbiddenException("This record is outside your data scope", "DATA_SCOPE_DENIED");
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("cars")
    class Cars {

        @Mock CarRepository carRepository;
        @Mock CarMapper carMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks CarServiceImpl service;

        @Test
        @DisplayName("restricted list uses the scoped specification, not the unscoped findAll")
        @SuppressWarnings("unchecked")
        void listRestricted() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.of(SCOPE_3));
            when(carRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

            service.getAllCars(0, 20);

            verify(carRepository).findAll(any(Specification.class), any(Pageable.class));
            verify(carRepository, never()).findAll(any(Pageable.class));
        }

        @Test
        @DisplayName("unrestricted list keeps the original query")
        void listUnrestricted() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.empty());
            when(carRepository.findAll(any(Pageable.class))).thenReturn(Page.empty());

            service.getAllCars(0, 20);

            verify(carRepository).findAll(any(Pageable.class));
        }

        @Test
        @DisplayName("restricted search uses a specification; unrestricted keeps the JPQL search")
        @SuppressWarnings("unchecked")
        void searchRestrictedAndNot() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.of(SCOPE_3));
            when(carRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

            service.searchCars(CarStatus.AVAILABLE, null, "Toyota", null, 2018, null, null, null, 0, 20);

            verify(carRepository).findAll(any(Specification.class), any(Pageable.class));
            verify(carRepository, never()).searchCars(any(), any(), any(), any(), any(), any(), any(), any(), any());
        }

        @Test
        @DisplayName("by-id read asks the filter with the car's location and the CAR ACL type")
        void detailGuard() {
            Car car = new Car();
            car.setId(10L);
            car.setStorageLocation(location(5));
            when(carRepository.findById(10L)).thenReturn(Optional.of(car));
            doThrow(denied()).when(dataScopeFilter).assertLocationAllowed(5L, ResourceType.CAR, 10L);

            assertThatThrownBy(() -> service.getCarById(10L))
                    .isInstanceOf(ForbiddenException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "DATA_SCOPE_DENIED");
            verify(carMapper, never()).toResponse(any());
        }

        @Test
        @DisplayName("an out-of-scope car cannot be updated, moved or deleted")
        void writesGuarded() {
            Car car = new Car();
            car.setId(10L);
            car.setStatus(CarStatus.AVAILABLE);
            car.setStorageLocation(location(5));
            when(carRepository.findById(10L)).thenReturn(Optional.of(car));
            doThrow(denied()).when(dataScopeFilter).assertLocationAllowed(5L, ResourceType.CAR, 10L);

            assertThatThrownBy(() -> service.deleteCar(10L)).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> service.moveCarToLocation(10L, 3L)).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> service.updateCarStatus(10L, CarStatus.MAINTENANCE)).isInstanceOf(ForbiddenException.class);
            verify(carRepository, never()).delete(any(Car.class));
            verify(carRepository, never()).save(any());
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("motorcycles")
    class Motorcycles {

        @Mock MotorcycleRepository motorcycleRepository;
        @Mock MotorcycleMapper motorcycleMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks MotorcycleServiceImpl service;

        private Motorcycle at(long id, Long locationId) {
            Motorcycle m = new Motorcycle();
            m.setId(id);
            m.setStatus(MotorcycleStatus.AVAILABLE);
            if (locationId != null) {
                m.setStorageLocation(location(locationId));
            }
            return m;
        }

        @Test
        @DisplayName("list-style results are filtered to the employee's locations")
        void listFiltered() {
            Motorcycle inScope = at(1, 3L);
            Motorcycle outOfScope = at(2, 5L);
            Motorcycle unlocated = at(3, null);
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.of(SCOPE_3));
            when(motorcycleRepository.findByStatus(MotorcycleStatus.AVAILABLE))
                    .thenReturn(List.of(inScope, outOfScope, unlocated));
            when(motorcycleMapper.toResponseList(any())).thenAnswer(inv -> {
                List<Motorcycle> in = inv.getArgument(0);
                return in.stream().map(m -> MotorcycleResponse.builder().id(m.getId()).build()).toList();
            });

            List<MotorcycleResponse> result = service.getAvailableMotorcycles();

            assertThat(result).extracting(MotorcycleResponse::getId).containsExactly(1L);
        }

        @Test
        @DisplayName("unrestricted employees get the list unchanged")
        void listUnfiltered() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.empty());
            List<Motorcycle> all = List.of(at(1, 3L), at(2, 5L));
            when(motorcycleRepository.findByStatus(MotorcycleStatus.AVAILABLE)).thenReturn(all);
            when(motorcycleMapper.toResponseList(all)).thenReturn(List.of(new MotorcycleResponse(), new MotorcycleResponse()));

            assertThat(service.getAvailableMotorcycles()).hasSize(2);
        }

        @Test
        @DisplayName("restricted paged list and price range use specifications")
        @SuppressWarnings("unchecked")
        void pagedRestricted() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.of(SCOPE_3));
            when(motorcycleRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

            service.getAllMotorcycles(0, 20, "createdAt", "desc");
            service.getMotorcyclesByPriceRange(java.math.BigDecimal.ZERO, java.math.BigDecimal.TEN, 0, 20);
            service.searchMotorcycles("yamaha", 0, 20);

            verify(motorcycleRepository, org.mockito.Mockito.times(3)).findAll(any(Specification.class), any(Pageable.class));
            verify(motorcycleRepository, never()).findAll(any(Pageable.class));
            verify(motorcycleRepository, never()).findByPriceRange(any(), any(), any());
            verify(motorcycleRepository, never()).searchMotorcycles(any(), any());
        }

        @Test
        @DisplayName("by-id read of an out-of-scope motorcycle is denied")
        void detailGuard() {
            Motorcycle m = at(10, 5L);
            when(motorcycleRepository.findById(10L)).thenReturn(Optional.of(m));
            doThrow(denied()).when(dataScopeFilter).assertLocationAllowed(5L, null, null);

            assertThatThrownBy(() -> service.getMotorcycleById(10L)).isInstanceOf(ForbiddenException.class);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("inquiries (ASSIGNMENT scope)")
    class Inquiries {

        @Mock InquiryRepository inquiryRepository;
        @Mock InquiryMapper inquiryMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks InquiryServiceImpl service;

        @Test
        @DisplayName("restricted list only queries the employee's own inquiries")
        @SuppressWarnings("unchecked")
        void listRestricted() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(new ScopeContext(null, 7L, null)));
            when(inquiryRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

            service.getAllInquiries(0, 20);
            service.getInquiriesByStatus(com.wheelshiftpro.enums.InquiryStatus.OPEN, 0, 20);

            verify(inquiryRepository, org.mockito.Mockito.times(2)).findAll(any(Specification.class), any(Pageable.class));
            verify(inquiryRepository, never()).findAll(any(Pageable.class));
            verify(inquiryRepository, never()).findByStatus(any(), any());
        }

        @Test
        @DisplayName("by-id read of an inquiry assigned to someone else is denied")
        void detailGuard() {
            Employee assignee = new Employee();
            assignee.setId(8L);
            Inquiry inquiry = new Inquiry();
            inquiry.setId(4L);
            inquiry.setAssignedEmployee(assignee);
            when(inquiryRepository.findById(4L)).thenReturn(Optional.of(inquiry));
            enforce(dataScopeFilter, new ScopeContext(null, 7L, null));

            assertThatThrownBy(() -> service.getInquiryById(4L)).isInstanceOf(ForbiddenException.class);
            verify(inquiryMapper, never()).toResponse(any());
        }

        @Test
        @DisplayName("an unassigned inquiry is outside an ASSIGNMENT scope")
        void unassigned() {
            Inquiry inquiry = new Inquiry();
            inquiry.setId(4L);
            when(inquiryRepository.findById(4L)).thenReturn(Optional.of(inquiry));
            enforce(dataScopeFilter, new ScopeContext(null, 7L, null));

            assertThatThrownBy(() -> service.getInquiryById(4L)).isInstanceOf(ForbiddenException.class);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("tasks (ASSIGNMENT scope)")
    class Tasks {

        @Mock TaskRepository taskRepository;
        @Mock TaskMapper taskMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks TaskServiceImpl service;

        @Test
        @DisplayName("restricted list, status and priority queries are scoped to the employee's tasks")
        @SuppressWarnings("unchecked")
        void listsRestricted() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(new ScopeContext(null, 7L, null)));
            when(taskRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

            service.getAllTasks(null, 0, 20);
            service.getTasksByStatus(TaskStatus.TODO, 0, 20);
            service.getTasksByPriority(com.wheelshiftpro.enums.TaskPriority.HIGH, 0, 20);

            verify(taskRepository, org.mockito.Mockito.times(3)).findAll(any(Specification.class), any(Pageable.class));
            verify(taskRepository, never()).findAll(any(Pageable.class));
            verify(taskRepository, never()).findByStatus(any(), any());
            verify(taskRepository, never()).findByPriority(any(), any());
        }

        @Test
        @DisplayName("unrestricted: plain list keeps the original repository call")
        void listUnrestricted() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
            when(taskRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

            service.getAllTasks(null, 0, 20);

            verify(taskRepository).findAll(any(Pageable.class));
        }

        @Test
        @DisplayName("by-id read and status change are denied for a task assigned to someone else")
        void guards() {
            Employee other = new Employee();
            other.setId(8L);
            Task task = new Task();
            task.setId(2L);
            task.setAssignee(other);
            task.setStatus(TaskStatus.TODO);
            when(taskRepository.findById(2L)).thenReturn(Optional.of(task));
            enforce(dataScopeFilter, new ScopeContext(null, 7L, null));

            assertThatThrownBy(() -> service.getTaskById(2L)).isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> service.updateTaskStatus(2L, TaskStatus.IN_PROGRESS)).isInstanceOf(ForbiddenException.class);
            verify(taskRepository, never()).save(any());
        }
    }

    /** Makes the mocked filter evaluate the service's visibility predicate against {@code scope}, like the real one. */
    @SuppressWarnings("unchecked")
    static void enforce(DataScopeFilter filter, ScopeContext scope) {
        org.mockito.Mockito.lenient().when(filter.restriction()).thenReturn(Optional.of(scope));
        org.mockito.Mockito.lenient().doAnswer(invocation -> {
            java.util.function.Predicate<ScopeContext> visible = invocation.getArgument(0);
            if (!visible.test(scope)) {
                throw denied();
            }
            return null;
        }).when(filter).check(any(), any(), any());
    }
}
