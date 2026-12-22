package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.dashboard.DashboardQueries;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.config.JacksonConfig;
import com.wheelshiftpro.dto.response.dashboard.FinanceDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.InspectorDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.SalesDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.StoreManagerDashboardResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.CarMovement;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.repository.CarInspectionRepository;
import com.wheelshiftpro.repository.CarMovementRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.MotorcycleMovementRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.repository.TaskRepository;
import com.wheelshiftpro.service.notifications.NotificationService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Dashboards must not present made-up numbers (issue 010): on an empty database every figure is zero, empty or
 * null, and fields without a data source are null rather than a constant.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DashboardPlaceholdersTest {

    @Mock CarRepository carRepository;
    @Mock SaleRepository saleRepository;
    @Mock InquiryRepository inquiryRepository;
    @Mock ReservationRepository reservationRepository;
    @Mock EmployeeRepository employeeRepository;
    @Mock CarInspectionRepository carInspectionRepository;
    @Mock FinancialTransactionRepository financialTransactionRepository;
    @Mock StorageLocationRepository storageLocationRepository;
    @Mock TaskRepository taskRepository;
    @Mock NotificationService notificationService;
    @Mock DataScopeFilter dataScopeFilter;
    @Mock CarMovementRepository carMovementRepository;
    @Mock MotorcycleMovementRepository motorcycleMovementRepository;
    @Mock com.wheelshiftpro.repository.MotorcycleRepository motorcycleRepository;
    @Mock com.wheelshiftpro.repository.MotorcycleInspectionRepository motorcycleInspectionRepository;
    @InjectMocks DashboardServiceImpl dashboard;

    /** The constants the dashboards used to return. */
    private static final Set<String> PLACEHOLDERS = Set.of("85000", "2000000", "31.5", "45.0", "5.5", "42.0",
            "\"SUV\"", "\"Sedan\"", "\"Luxury\"", "\"Main Location\"");

    private final ObjectMapper json = new JacksonConfig().objectMapper();

    @BeforeEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void emptyDatabase() {
        when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
        when(dataScopeFilter.locationRestriction()).thenReturn(Optional.empty());
        Page<Object> empty = new PageImpl<>(List.of());
        when(saleRepository.findAll(any(Pageable.class))).thenReturn((Page) empty);
        when(carInspectionRepository.findAll(any(Pageable.class))).thenReturn((Page) empty);
        when(financialTransactionRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn((Page) empty);
        when(taskRepository.findByAssigneeId(any(), any())).thenReturn((Page) empty);
        when(carMovementRepository.findByMovedAtBetween(any(), any(), any())).thenReturn((Page) empty);
        when(carRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn((Page) empty);
        when(carRepository.findAll(any(Pageable.class))).thenReturn((Page) empty);
        when(notificationService.getNotificationsForRecipient(any(), any(), any(), any())).thenReturn((Page) empty);
        queries = emptyQueries();
        ReflectionTestUtils.setField(dashboard, "queries", queries);
    }

    private DashboardQueries queries;

    /** DashboardQueries answering "empty database" for every query (issue 032 moved the reads there). */
    static DashboardQueries emptyQueries() {
        return org.mockito.Mockito.mock(DashboardQueries.class, inv -> {
            Class<?> type = inv.getMethod().getReturnType();
            if (type == DashboardQueries.SaleTotals.class) {
                return DashboardQueries.SaleTotals.EMPTY;
            }
            if (type == DashboardQueries.ProfitTotals.class) {
                return new DashboardQueries.ProfitTotals(0, BigDecimal.ZERO, BigDecimal.ZERO, null);
            }
            if (type == DashboardQueries.InspectionStats.class) {
                return new DashboardQueries.InspectionStats(0, 0, 0, 0, 0, BigDecimal.ZERO);
            }
            if (type == DashboardQueries.Turnover.class) {
                return DashboardQueries.Turnover.NONE;
            }
            if (type == BigDecimal.class) {
                return BigDecimal.ZERO;
            }
            if (type == java.util.Map.class) {
                return new java.util.HashMap<>();
            }
            if (type == List.class) {
                return new ArrayList<>();
            }
            return org.mockito.Mockito.RETURNS_DEFAULTS.answer(inv);
        });
    }

    /**
     * Null, or left out of the JSON. The parent object must exist, so a misspelled path fails instead of
     * passing as "missing".
     */
    private static boolean absent(JsonNode root, String path) {
        String parent = path.substring(0, path.lastIndexOf('/'));
        assertThat(root.at(parent).isContainerNode()).as("parent of " + path + " exists").isTrue();
        JsonNode value = root.at(path);
        return value.isNull() || value.isMissingNode();
    }

    private JsonNode toJson(Object response) throws Exception {
        String text = json.writeValueAsString(response);
        PLACEHOLDERS.forEach(p -> assertThat(text).as("placeholder " + p).doesNotContain(p));
        return json.readTree(text);
    }

    @Test
    @DisplayName("finance: no fake aging, budget, margin or category")
    void finance() throws Exception {
        FinanceDashboardResponse response = dashboard.getFinanceDashboard(1L);
        JsonNode node = toJson(response);

        assertThat(absent(node, "/aging/overduePayments")).isTrue();
        assertThat(absent(node, "/aging/overdueAmount")).isTrue();
        assertThat(node.at("/aging/pendingDeposits").asLong(-1)).isZero(); // counted from the reservations
        assertThat(absent(node, "/budgetTracking/totalBudget")).isTrue();
        assertThat(absent(node, "/budgetTracking/remaining")).isTrue();
        assertThat(absent(node, "/profitability/avgMargin")).isTrue();
        assertThat(absent(node, "/profitability/bestPerformingCategory")).isTrue();
        assertThat(absent(node, "/transactions/pendingCount")).isTrue();
    }

    @Test
    @DisplayName("finance: margin and best category come from sales; budget from configuration")
    void financeFromData() {
        CarModel suv = CarModel.builder().make("Toyota").model("Fortuner").bodyType("SUV").build();
        Car car = Car.builder().carModel(suv).purchasePrice(new BigDecimal("80")).status(CarStatus.SOLD).build();
        car.setId(1L);
        Sale sale = Sale.builder().car(car).salePrice(new BigDecimal("100")).build();
        when(queries.profitTotals(any())).thenReturn(new DashboardQueries.ProfitTotals(1, new BigDecimal("100"),
                new BigDecimal("80"), 20.0));
        when(queries.bestBodyType(any())).thenReturn("SUV");
        when(queries.firstSales(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(sale));
        ReflectionTestUtils.setField(dashboard, "financeTotalBudget", new BigDecimal("1000"));

        FinanceDashboardResponse response = dashboard.getFinanceDashboard(1L);

        assertThat(response.getProfitability().getAvgMargin()).isEqualTo(20.0);
        assertThat(response.getProfitability().getBestPerformingCategory()).isEqualTo("SUV");
        assertThat(response.getBudgetTracking().getTotalBudget()).isEqualByComparingTo("1000");
        assertThat(response.getBudgetTracking().getUtilizationRate()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("inspector: queue and per-location counts are counted; the unknown inspection time stays absent")
    void inspector() throws Exception {
        StorageLocation location = StorageLocation.builder().name("Yard").totalCapacity(10).build();
        location.setId(1L);
        when(queries.locations(any())).thenReturn(List.of(location));

        InspectorDashboardResponse response = dashboard.getInspectorDashboard(1L);
        JsonNode node = toJson(response);

        for (String field : List.of("pendingInspections", "scheduledToday", "scheduledThisWeek", "overdue")) {
            assertThat(node.at("/inspectionQueue/" + field).asLong(-1)).as(field).isZero();
        }
        assertThat(absent(node, "/personalStats/avgInspectionTime")).isTrue();
        // issue 026/028: now real — cars with no inspection in the last year
        assertThat(node.at("/vehicleStatus/needingInspection").isNumber()).isTrue();
        assertThat(node.at("/locationSummary/0/pendingInspections").asLong(-1)).isZero();
    }

    @Test
    @DisplayName("sales: follow-ups are counted; no target unless one is configured")
    void sales() throws Exception {
        SalesDashboardResponse response = dashboard.getSalesDashboard(1L);
        JsonNode node = toJson(response);

        assertThat(node.at("/pipeline/followUpToday").asLong(-1)).isZero();
        assertThat(node.at("/pipeline/followUpThisWeek").asLong(-1)).isZero();
        assertThat(absent(node, "/performance/monthlyTarget")).isTrue();
        assertThat(absent(node, "/performance/targetProgress")).isTrue();
        assertThat(node.at("/personalStats/activeReservations").asLong()).isZero();
    }

    @Test
    @DisplayName("store manager: real movement counts, maintenance by real location, no fake performance")
    void storeManager() throws Exception {
        StorageLocation yard = StorageLocation.builder().name("North Yard").totalCapacity(10).build();
        yard.setId(1L);
        Car inMaintenance = Car.builder().status(CarStatus.MAINTENANCE).storageLocation(yard).build();
        inMaintenance.setId(5L);
        when(carRepository.countByStatus(CarStatus.MAINTENANCE)).thenReturn(1L);
        CarMovement moved = CarMovement.builder().id(9L).car(inMaintenance).toLocation(yard)
                .movedAt(LocalDateTime.now()).build();
        when(queries.carMovementsSince(any(), any())).thenReturn(1L);
        when(queries.recentCarMovements(any(), any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(moved));
        when(queries.maintenanceByLocation(any())).thenReturn(new java.util.HashMap<>(java.util.Map.of("North Yard", 1L)));

        StoreManagerDashboardResponse response = dashboard.getStoreManagerDashboard(1L);
        JsonNode node = toJson(response);

        assertThat(response.getMovements().getTodayMovements()).isEqualTo(1L);
        assertThat(response.getMovements().getThisWeekMovements()).isEqualTo(1L);
        assertThat(response.getMovements().getRecentMovements()).hasSize(1);
        assertThat(response.getMovements().getRecentMovements().get(0).getVehicleType()).isEqualTo("CAR");
        assertThat(absent(node, "/movements/pendingTransfers")).isTrue();
        assertThat(response.getMaintenanceStatus().getByLocation()).containsEntry("North Yard", 1L);
        assertThat(absent(node, "/maintenanceStatus/avgMaintenanceTime")).isTrue();
        assertThat(absent(node, "/performance/avgTurnoverDays")).isTrue();
        assertThat(absent(node, "/performance/fastestMovingCategory")).isTrue();
    }

    @Test
    @DisplayName("admin: inspectionsDue is not derived from cars in maintenance")
    void admin() throws Exception {
        when(carRepository.countByStatus(CarStatus.MAINTENANCE)).thenReturn(7L);

        JsonNode node = toJson(dashboard.getAdminDashboard(1L));

        assertThat(node.at("/alerts/inspectionsDue").asLong(-1)).isZero();
    }
}
