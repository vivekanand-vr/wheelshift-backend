package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.client.AIServiceClient;
import com.wheelshiftpro.dto.ai.LeadScoreBatchResponseDto;
import com.wheelshiftpro.dto.ai.LeadScoreDto;
import com.wheelshiftpro.dto.ai.SimilarVehicleDto;
import com.wheelshiftpro.dto.ai.SimilarVehiclesResponseDto;
import com.wheelshiftpro.dto.response.LeadScoreBatchResponse;
import com.wheelshiftpro.dto.response.SimilarCarsResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarInspection;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.MotorcycleInspection;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.mapper.CarInspectionMapper;
import com.wheelshiftpro.mapper.MotorcycleInspectionMapper;
import com.wheelshiftpro.repository.CarInspectionRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.MotorcycleInspectionRepository;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ScopeContext;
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
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.wheelshiftpro.service.impl.DataScopeEnforcementTest.enforce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Read paths that used to bypass data scopes (issue 003): inventory value, inspection lists, lead scoring,
 * recommendations and the finance dashboard's recent transactions. Each case runs once for an employee
 * restricted to location 1 and, where the code path differs, once unrestricted. Vehicle movements are
 * covered in {@link VehicleMovementServiceImplTest}.
 */
@DisplayName("Data scopes on read paths (issue 003)")
class DataScopeReadPathsTest {

    private static final LocationScope LOCATION_1 = new LocationScope(Set.of(1L), Set.of());
    private static final ScopeContext NORTH_ONLY = new ScopeContext(LOCATION_1, null, null);

    private static StorageLocation location(long id) {
        StorageLocation location = new StorageLocation();
        location.setId(id);
        return location;
    }

    private static Car carAt(long id, long locationId) {
        Car car = new Car();
        car.setId(id);
        car.setStorageLocation(location(locationId));
        car.setCarModel(CarModel.builder().make("Honda").model("City").build());
        return car;
    }

    /** Stubs the location check like the real filter: anything outside location 1 is denied. */
    private static void enforceLocation(DataScopeFilter filter) {
        enforce(filter, NORTH_ONLY);
        lenient().doAnswer(invocation -> {
            if (!NORTH_ONLY.allowsLocation(invocation.getArgument(0))) {
                throw new ForbiddenException("Out of scope", "DATA_SCOPE_DENIED");
            }
            return null;
        }).when(filter).assertLocationAllowed(any(), any(), any());
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("GET /cars/inventory-value")
    class InventoryValue {

        @Mock CarRepository carRepository;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks CarServiceImpl service;

        @Test
        @DisplayName("location-scoped → sum of the in-stock cars the employee can see")
        @SuppressWarnings("unchecked")
        void scoped() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.of(LOCATION_1));
            Car a = carAt(1L, 1L);
            a.setPurchasePrice(new BigDecimal("100000"));
            Car b = carAt(2L, 1L);
            b.setPurchasePrice(new BigDecimal("50000"));
            when(carRepository.findAll(any(Specification.class))).thenReturn(List.of(a, b));

            assertThat(service.calculateInventoryValue()).isEqualByComparingTo("150000");
            verify(carRepository, never()).calculateTotalInventoryValue();
        }

        @Test
        @DisplayName("unrestricted → the total over every location")
        void unrestricted() {
            when(dataScopeFilter.locationRestriction()).thenReturn(Optional.empty());
            when(carRepository.calculateTotalInventoryValue()).thenReturn(new BigDecimal("999"));

            assertThat(service.calculateInventoryValue()).isEqualByComparingTo("999");
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("GET /car-inspections/date-range")
    class CarInspectionsByDate {

        @Mock CarInspectionRepository carInspectionRepository;
        @Mock CarInspectionMapper carInspectionMapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks CarInspectionServiceImpl service;

        @Test
        @DisplayName("scoped → filtered inside the query, not the unscoped date query")
        @SuppressWarnings("unchecked")
        void scoped() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(NORTH_ONLY));
            Page<CarInspection> empty = new PageImpl<>(List.of());
            when(carInspectionRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(empty);

            service.getInspectionsByDateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), 0, 20);

            verify(carInspectionRepository).findAll(any(Specification.class), any(Pageable.class));
            verify(carInspectionRepository, never()).findByInspectionDateBetween(any(), any(), any());
        }

        @Test
        @DisplayName("unrestricted → plain date query")
        void unrestricted() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
            when(carInspectionRepository.findByInspectionDateBetween(any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

            service.getInspectionsByDateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), 0, 20);

            verify(carInspectionRepository).findByInspectionDateBetween(any(), any(), any());
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("motorcycle inspection lists")
    class MotorcycleInspectionLists {

        @Mock MotorcycleInspectionRepository repository;
        @Mock MotorcycleInspectionMapper mapper;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks MotorcycleInspectionServiceImpl service;

        @Test
        @DisplayName("every list is one scoped, paged query (no load-everything-and-slice)")
        @SuppressWarnings("unchecked")
        void scopedPagedQueries() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(NORTH_ONLY));
            when(repository.findAll(any(Specification.class), any(Pageable.class)))
                    .thenAnswer(invocation -> new PageImpl<MotorcycleInspection>(List.of(), invocation.getArgument(1), 0));

            service.getFailedInspections(1, 10);
            service.getInspectionsRequiringRepair(0, 10);
            service.getInspectionsWithAccidentHistory(0, 10);
            service.getInspectionsByDateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1), 0, 10);
            service.getInspectionsByCondition("GOOD", 0, 10);

            ArgumentCaptor<Pageable> pages = ArgumentCaptor.forClass(Pageable.class);
            verify(repository, org.mockito.Mockito.times(5)).findAll(any(Specification.class), pages.capture());
            assertThat(pages.getAllValues().get(0).getPageNumber()).isEqualTo(1);
            assertThat(pages.getAllValues()).allSatisfy(p ->
                    assertThat(p.getSort()).isEqualTo(Sort.by("inspectionDate").descending()));
            verify(repository, never()).findByPassedFalse();
            verify(repository, never()).findByRequiresRepairTrue();
            verify(repository, never()).findByHasAccidentHistoryTrue();
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("lead scoring")
    class LeadScoring {

        @Mock InquiryRepository inquiryRepository;
        @Mock AIServiceClient aiServiceClient;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks LeadScoringServiceImpl service;

        private Inquiry inquiryAt(long id, long locationId) {
            Client client = Client.builder().name("Asha").email("asha@example.com").build();
            client.setId(70L + id);
            Inquiry inquiry = Inquiry.builder().car(carAt(100L + id, locationId)).client(client).build();
            inquiry.setId(id);
            return inquiry;
        }

        @Test
        @DisplayName("single inquiry outside scope → 403 and the AI service is not called")
        void singleDenied() {
            when(inquiryRepository.findById(2L)).thenReturn(Optional.of(inquiryAt(2L, 2L)));
            enforce(dataScopeFilter, NORTH_ONLY);

            assertThatThrownBy(() -> service.scoreInquiry(2L)).isInstanceOf(ForbiddenException.class);
            verify(aiServiceClient, never()).scoreInquiry(any());
        }

        @Test
        @DisplayName("batch → only in-scope inquiries go to the AI; the rest are reported as failed")
        void batchFiltered() {
            when(inquiryRepository.findAllById(List.of(1L, 2L, 3L)))
                    .thenReturn(List.of(inquiryAt(1L, 1L), inquiryAt(2L, 2L)));
            enforce(dataScopeFilter, NORTH_ONLY);
            when(aiServiceClient.scoreInquiriesBatch(List.of(1L))).thenReturn(Optional.of(new LeadScoreBatchResponseDto(
                    List.of(new LeadScoreDto(1L, 71L, 80, "HIGH", null, false, null)), 1, List.of())));

            LeadScoreBatchResponse response = service.scoreInquiriesBatch(List.of(1L, 2L, 3L));

            assertThat(response.getResults()).extracting("inquiryId").containsExactly(1L);
            assertThat(response.getFailedIds()).containsExactlyInAnyOrder(2L, 3L);
        }

        @Test
        @DisplayName("batch with nothing in scope → no AI call")
        void batchNothingVisible() {
            when(inquiryRepository.findAllById(List.of(2L))).thenReturn(List.of(inquiryAt(2L, 2L)));
            enforce(dataScopeFilter, NORTH_ONLY);

            LeadScoreBatchResponse response = service.scoreInquiriesBatch(List.of(2L));

            assertThat(response.getResults()).isEmpty();
            assertThat(response.getFailedIds()).containsExactly(2L);
            verify(aiServiceClient, never()).scoreInquiriesBatch(anyList());
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("recommendations")
    class Recommendations {

        @Mock CarRepository carRepository;
        @Mock com.wheelshiftpro.repository.MotorcycleRepository motorcycleRepository;
        @Mock AIServiceClient aiServiceClient;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks RecommendationServiceImpl service;

        @Test
        @DisplayName("source car outside scope → 403 and the AI service is not called")
        void sourceDenied() {
            when(carRepository.findById(5L)).thenReturn(Optional.of(carAt(5L, 2L)));
            enforceLocation(dataScopeFilter);

            assertThatThrownBy(() -> service.getSimilarCars(5L, 3)).isInstanceOf(ForbiddenException.class);
            verify(dataScopeFilter).assertLocationAllowed(2L, ResourceType.CAR, 5L);
            verify(aiServiceClient, never()).getSimilarVehicles(any(), any(), any(Integer.class));
        }

        @Test
        @DisplayName("suggested cars outside scope are left out")
        void suggestionsFiltered() {
            when(carRepository.findById(5L)).thenReturn(Optional.of(carAt(5L, 1L)));
            enforceLocation(dataScopeFilter);
            when(aiServiceClient.getSimilarVehicles(5L, "car", 3)).thenReturn(Optional.of(new SimilarVehiclesResponseDto(
                    5L, "car", List.of(new SimilarVehicleDto(6L, 0.9, "same model", null),
                            new SimilarVehicleDto(7L, 0.8, "similar price", null)), "content", false)));
            when(carRepository.findAllById(List.of(6L, 7L))).thenReturn(List.of(carAt(6L, 1L), carAt(7L, 2L)));

            SimilarCarsResponse response = service.getSimilarCars(5L, 3);

            assertThat(response.getSimilarCars()).extracting("id").containsExactly(6L);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("GET /dashboard/finance → recent transactions")
    class FinanceRecentTransactions {

        @Mock FinancialTransactionRepository financialTransactionRepository;
        @Mock com.wheelshiftpro.service.dashboard.DashboardQueries queries;
        @Mock DataScopeFilter dataScopeFilter;
        @InjectMocks DashboardServiceImpl service;

        @Test
        @DisplayName("the 5 latest by transactionDate, through the scoped specification")
        @SuppressWarnings("unchecked")
        void latestFiveScoped() {
            when(dataScopeFilter.restriction()).thenReturn(Optional.of(NORTH_ONLY));
            FinancialTransaction tx = FinancialTransaction.builder()
                    .transactionType(com.wheelshiftpro.enums.TransactionType.SALE)
                    .amount(BigDecimal.TEN).transactionDate(LocalDateTime.of(2026, 3, 1, 10, 0)).build();
            tx.setId(1L);
            // the month's completed count is a scoped COUNT query (issue 032)
            when(queries.transactionsSince(any(), any())).thenReturn(0L);
            when(financialTransactionRepository.findAll(any(Specification.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(tx)));

            ReflectionTestUtils.invokeMethod(service, "buildTransactionSummary");

            ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
            verify(financialTransactionRepository).findAll(any(Specification.class), page.capture());
            assertThat(page.getValue().getPageSize()).isEqualTo(5);
            assertThat(page.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "transactionDate"));
            verify(financialTransactionRepository, never()).findAll(eq(org.springframework.data.domain.PageRequest.of(0, 5)));
        }
    }
}
