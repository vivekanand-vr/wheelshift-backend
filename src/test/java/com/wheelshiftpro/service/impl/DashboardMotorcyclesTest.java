package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.dashboard.AdminDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.InspectorDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.SalesDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.StoreManagerDashboardResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleInspection;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.repository.CarInspectionRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleInspectionRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ScopeContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Issue 028: inventory and inspection widgets include motorcycles, with a per-type breakdown, and are scoped. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Dashboards: cars and motorcycles")
class DashboardMotorcyclesTest {

    @Mock CarRepository carRepository;
    @Mock MotorcycleRepository motorcycleRepository;
    @Mock CarInspectionRepository carInspectionRepository;
    @Mock MotorcycleInspectionRepository motorcycleInspectionRepository;
    @Mock com.wheelshiftpro.repository.SaleRepository saleRepository;
    @Mock com.wheelshiftpro.repository.InquiryRepository inquiryRepository;
    @Mock com.wheelshiftpro.repository.ReservationRepository reservationRepository;
    @Mock com.wheelshiftpro.repository.EmployeeRepository employeeRepository;
    @Mock DataScopeFilter dataScopeFilter;
    @InjectMocks DashboardServiceImpl dashboard;

    private Car car(long id, CarStatus status, String price, int daysAgo) {
        CarModel model = new CarModel();
        model.setMake("Toyota");
        model.setModel("Corolla");
        Car c = Car.builder().vinNumber("CAR" + id).status(status).carModel(model)
                .sellingPrice(new BigDecimal(price)).purchaseDate(LocalDate.now().minusDays(daysAgo)).year(2022).build();
        c.setId(id);
        return c;
    }

    private Motorcycle moto(long id, MotorcycleStatus status, String price, int daysAgo) {
        MotorcycleModel model = new MotorcycleModel();
        model.setMake("Honda");
        model.setModel("CB350");
        Motorcycle m = Motorcycle.builder().vinNumber("MOTO" + id).status(status).motorcycleModel(model)
                .sellingPrice(new BigDecimal(price)).purchaseDate(LocalDate.now().minusDays(daysAgo))
                .manufactureYear(2023).build();
        m.setId(id);
        return m;
    }

    @BeforeEach
    void unscopedInventory() {
        when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
        when(carRepository.count()).thenReturn(1L);
        when(carRepository.countByStatus(any())).thenReturn(0L);
        when(carRepository.countByStatus(CarStatus.AVAILABLE)).thenReturn(1L);
        when(carRepository.findByStatus(CarStatus.AVAILABLE)).thenReturn(List.of(car(1, CarStatus.AVAILABLE, "100000", 90)));
        when(carRepository.findByStatus(CarStatus.MAINTENANCE)).thenReturn(List.of());
        when(carRepository.findByStatusAndPurchaseDateBefore(any(), any(), any()))
                .thenReturn(List.of(car(1, CarStatus.AVAILABLE, "100000", 90)));
        when(motorcycleRepository.count()).thenReturn(3L);
        when(motorcycleRepository.countByStatus(any())).thenReturn(0L);
        when(motorcycleRepository.countByStatus(MotorcycleStatus.AVAILABLE)).thenReturn(2L);
        when(motorcycleRepository.countByStatus(MotorcycleStatus.MAINTENANCE)).thenReturn(1L);
        when(motorcycleRepository.findByStatus(MotorcycleStatus.AVAILABLE)).thenReturn(List.of(
                moto(11, MotorcycleStatus.AVAILABLE, "5000", 120), moto(12, MotorcycleStatus.AVAILABLE, "7000", 10)));
        Motorcycle inShop = moto(13, MotorcycleStatus.MAINTENANCE, "4000", 30);
        StorageLocation yard = new StorageLocation();
        yard.setName("Yard");
        inShop.setStorageLocation(yard);
        when(motorcycleRepository.findByStatus(MotorcycleStatus.MAINTENANCE)).thenReturn(List.of(inShop));
    }

    @Test
    @DisplayName("admin overview and inventory health count motorcycles and break down by type")
    void adminInventory() {
        AdminDashboardResponse.OverviewStats overview = ReflectionTestUtils.invokeMethod(dashboard, "buildOverviewStats");
        assertThat(overview.getTotalCars()).isEqualTo(1);
        assertThat(overview.getTotalMotorcycles()).isEqualTo(3);
        assertThat(overview.getTotalVehicles()).isEqualTo(4);
        assertThat(overview.getAvailableVehicles()).isEqualTo(3);

        AdminDashboardResponse.InventoryHealth health = ReflectionTestUtils.invokeMethod(dashboard, "buildInventoryHealth");
        assertThat(health.getTotalValue()).isEqualByComparingTo("112000");
        assertThat(health.getMotorcyclesByStatus()).containsEntry("AVAILABLE", 2L).containsEntry("MAINTENANCE", 1L);
        assertThat(health.getByType()).containsEntry("CAR", 1L).containsEntry("MOTORCYCLE", 3L);
        assertThat(health.getAgingInventory()).extracting(AdminDashboardResponse.AgingInventoryItem::getVehicleType)
                .containsExactly("MOTORCYCLE", "CAR"); // 120 days, then 90 days
    }

    @Test
    @DisplayName("sales inventory summary and featured vehicles include motorcycles")
    void salesSummary() {
        SalesDashboardResponse.InventorySummary summary = ReflectionTestUtils.invokeMethod(dashboard, "buildInventorySummary");

        assertThat(summary.getTotalAvailable()).isEqualTo(3);
        assertThat(summary.getByType()).containsEntry("CAR", 1L).containsEntry("MOTORCYCLE", 2L);
        assertThat(summary.getNewArrivals()).isEqualTo(1);
        assertThat(summary.getFeatured()).extracting(SalesDashboardResponse.FeaturedCar::getVehicleType)
                .containsExactly("CAR", "MOTORCYCLE", "MOTORCYCLE");
    }

    @Test
    @DisplayName("store manager distribution and maintenance include motorcycles")
    void storeManager() {
        when(dataScopeFilter.restriction()).thenReturn(Optional.empty());
        StoreManagerDashboardResponse.MaintenanceStatus maintenance =
                ReflectionTestUtils.invokeMethod(dashboard, "buildMaintenanceStatus");
        assertThat(maintenance.getVehiclesInMaintenance()).isEqualTo(1);
        assertThat(maintenance.getByLocation()).containsEntry("Yard", 1L);
    }

    @Test
    @DisplayName("inspector stats include motorcycle inspections and the inspector's own work")
    void inspector() {
        Employee me = new Employee();
        me.setId(9L);
        MotorcycleInspection failed = new MotorcycleInspection();
        failed.setInspector(me);
        failed.setInspectionDate(LocalDate.now());
        failed.setPassed(false);
        MotorcycleInspection ok = new MotorcycleInspection();
        ok.setInspector(me);
        ok.setInspectionDate(LocalDate.now().minusMonths(2));
        ok.setPassed(true);
        when(carInspectionRepository.findAll()).thenReturn(List.of());
        when(motorcycleInspectionRepository.findAll()).thenReturn(List.of(failed, ok));
        when(carRepository.count(any(Specification.class))).thenReturn(4L);

        InspectorDashboardResponse.VehicleStatus status = ReflectionTestUtils.invokeMethod(dashboard, "buildVehicleStatus");
        assertThat(status.getFailedInspections()).isEqualTo(1);
        assertThat(status.getInMaintenance()).isEqualTo(1);
        assertThat(status.getNeedingInspection()).isEqualTo(4);

        InspectorDashboardResponse.PersonalStats stats =
                ReflectionTestUtils.invokeMethod(dashboard, "buildInspectorPersonalStats", 9L);
        assertThat(stats.getTotalCompleted()).isEqualTo(2);
        assertThat(stats.getPassRate()).isEqualTo(50.0);
    }

    @Test
    @DisplayName("a location-scoped employee gets scoped motorcycle counts")
    void scoped() {
        ScopeContext scope = new ScopeContext(new LocationScope(java.util.Set.of(3L), java.util.Set.of()), null, null);
        when(dataScopeFilter.restriction()).thenReturn(Optional.of(scope));
        when(motorcycleRepository.count(any(Specification.class))).thenReturn(1L);

        long count = ReflectionTestUtils.invokeMethod(dashboard, "motorcycleCount", (MotorcycleStatus) null);

        assertThat(count).isEqualTo(1);
    }
}
