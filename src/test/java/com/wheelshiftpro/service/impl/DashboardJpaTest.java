package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.dashboard.DashboardQueries;
import com.wheelshiftpro.dto.response.dashboard.AdminDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.FinanceDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.InspectorDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.SalesDashboardResponse;
import com.wheelshiftpro.dto.response.dashboard.StoreManagerDashboardResponse;
import com.wheelshiftpro.entity.BaseEntity;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleInspection;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.repository.CarInspectionRepository;
import com.wheelshiftpro.repository.CarMovementRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.MotorcycleMovementRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.repository.TaskRepository;
import com.wheelshiftpro.service.notifications.NotificationService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ScopeContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Issue 032: the dashboards are computed with database aggregates and bounded pages. This runs the real
 * service and {@link DashboardQueries} on an in-memory H2 database (schema generated from the entities), checks
 * the figures unscoped and location-scoped (including the motorcycle figures of issue 028), and checks that the
 * number of SQL statements a dashboard needs does not grow with the number of sales.
 *
 * <p>Fixture: car A (AVAILABLE, North, 100 000, bought 90 days ago), car S (SOLD at North for 10 000, cost
 * 8 000, by E1); motorcycles M1 (AVAILABLE, Yard, 5 000, 120 days), M2 (AVAILABLE, Yard, 7 000, 10 days),
 * M3 (MAINTENANCE, Yard), MS (SOLD at Yard for 6 000, cost 5 000, by E2); two motorcycle inspections by E1, one
 * failed today, one passed two months ago.
 */
@DisplayName("Dashboards against a real database")
class DashboardJpaTest {

    private static LocalContainerEntityManagerFactoryBean factoryBean;
    private static EntityManagerFactory emf;

    private EntityManager em;
    private DataScopeFilter scopeFilter;
    private DashboardServiceImpl dashboard;

    private StorageLocation north, yard;
    private CarModel carModel;
    private Employee e1, e2;
    private Client client;
    private int vinCounter;

    @BeforeAll
    static void boot() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:dashboards;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE,YEAR,MONTH,DAY", "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("com.wheelshiftpro.entity");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.dialect", "org.hibernate.dialect.H2Dialect",
                "hibernate.generate_statistics", "true",
                "jakarta.persistence.validation.mode", "none"));
        factoryBean.afterPropertiesSet();
        emf = factoryBean.getObject();
    }

    @AfterAll
    static void shutdown() {
        factoryBean.destroy();
    }

    @BeforeEach
    void seed() {
        em = emf.createEntityManager();
        JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
        SaleRepository sales = factory.getRepository(SaleRepository.class);
        CarRepository cars = factory.getRepository(CarRepository.class);
        MotorcycleRepository motorcycles = factory.getRepository(MotorcycleRepository.class);
        ReservationRepository reservations = factory.getRepository(ReservationRepository.class);
        EmployeeRepository employees = factory.getRepository(EmployeeRepository.class);
        StorageLocationRepository locations = factory.getRepository(StorageLocationRepository.class);
        CarMovementRepository carMovements = factory.getRepository(CarMovementRepository.class);
        MotorcycleMovementRepository motorcycleMovements = factory.getRepository(MotorcycleMovementRepository.class);

        DashboardQueries queries = new DashboardQueries(em, sales, cars, motorcycles, reservations, employees,
                locations, carMovements, motorcycleMovements);
        scopeFilter = mock(DataScopeFilter.class);
        when(scopeFilter.restriction()).thenReturn(Optional.empty());
        dashboard = new DashboardServiceImpl(cars, sales, factory.getRepository(InquiryRepository.class),
                reservations, employees, factory.getRepository(CarInspectionRepository.class),
                factory.getRepository(FinancialTransactionRepository.class),
                factory.getRepository(TaskRepository.class), mock(NotificationService.class), scopeFilter,
                motorcycles, queries, null);

        em.getTransaction().begin();
        north = persist(StorageLocation.builder().name("North").address("1 North St").totalCapacity(100).build());
        yard = persist(StorageLocation.builder().name("Yard").address("1 Yard St").totalCapacity(100).build());
        carModel = persist(CarModel.builder().make("Toyota").model("Corolla").variant("LE").bodyType("SEDAN").build());
        MotorcycleModel bikeModel = persist(MotorcycleModel.builder().make("Honda").model("CB350").year(2023).build());
        e1 = persist(Employee.builder().name("Rep One").email("e1@test").passwordHash("x").build());
        e2 = persist(Employee.builder().name("Rep Two").email("e2@test").passwordHash("x").build());
        client = persist(Client.builder().name("K1").email("k1@test").build());

        car(CarStatus.AVAILABLE, "100000", "80000", 90);
        Car soldCar = car(CarStatus.SOLD, "10000", "8000", 200);
        persist(Sale.builder().car(soldCar).vehicleType(VehicleType.CAR).client(client).employee(e1)
                .saleDate(LocalDateTime.now()).salePrice(new BigDecimal("10000")).build());

        Motorcycle m1 = moto(bikeModel, MotorcycleStatus.AVAILABLE, "5000", "4000", 120);
        moto(bikeModel, MotorcycleStatus.AVAILABLE, "7000", "6000", 10);
        moto(bikeModel, MotorcycleStatus.MAINTENANCE, "4000", "3000", 30);
        Motorcycle soldMoto = moto(bikeModel, MotorcycleStatus.SOLD, "6000", "5000", 60);
        persist(Sale.builder().motorcycle(soldMoto).vehicleType(VehicleType.MOTORCYCLE).client(client).employee(e2)
                .saleDate(LocalDateTime.now()).salePrice(new BigDecimal("6000")).build());

        persist(MotorcycleInspection.builder().motorcycle(m1).inspector(e1).inspectionDate(LocalDate.now())
                .overallCondition("POOR").passed(false).build());
        persist(MotorcycleInspection.builder().motorcycle(m1).inspector(e1)
                .inspectionDate(LocalDate.now().minusMonths(2)).overallCondition("GOOD").passed(true).build());
        em.flush();
        em.clear();
    }

    @AfterEach
    void rollback() {
        com.wheelshiftpro.security.RbacTestSupport.clear();
        em.getTransaction().rollback();
        em.close();
    }

    private Car car(CarStatus status, String selling, String purchase, int daysAgo) {
        return persist(Car.builder().carModel(carModel).vinNumber(String.format("CARVIN%011d", ++vinCounter))
                .year(2022).status(status).storageLocation(north)
                .sellingPrice(new BigDecimal(selling)).purchasePrice(new BigDecimal(purchase))
                .purchaseDate(LocalDate.now().minusDays(daysAgo)).build());
    }

    private Motorcycle moto(MotorcycleModel model, MotorcycleStatus status, String selling, String purchase,
                            int daysAgo) {
        return persist(Motorcycle.builder().motorcycleModel(model).vinNumber(String.format("MOTOVIN%010d", ++vinCounter))
                .manufactureYear(2023).status(status).storageLocation(yard)
                .sellingPrice(new BigDecimal(selling)).purchasePrice(new BigDecimal(purchase))
                .purchaseDate(LocalDate.now().minusDays(daysAgo)).build());
    }

    private void addCarSales(int count) {
        for (int i = 0; i < count; i++) {
            Car sold = car(CarStatus.SOLD, "10000", "8000", 200);
            persist(Sale.builder().car(sold).vehicleType(VehicleType.CAR).client(client).employee(e1)
                    .saleDate(LocalDateTime.now().minusMinutes(i + 1)).salePrice(new BigDecimal("10000")).build());
        }
        em.flush();
        em.clear();
    }

    private <T> T persist(T entity) {
        if (entity instanceof BaseEntity base) {
            base.setCreatedAt(LocalDateTime.now());
        }
        em.persist(entity);
        return entity;
    }

    private void onlyLocation(Long id) {
        when(scopeFilter.restriction()).thenReturn(Optional.of(
                new ScopeContext(new LocationScope(Set.of(id), Set.of()), null, null)));
    }

    @Test
    @DisplayName("admin: counts, revenue, stock value and aging include cars and motorcycles")
    void admin() {
        AdminDashboardResponse admin = dashboard.getAdminDashboard(e1.getId());

        assertThat(admin.getOverview().getTotalCars()).isEqualTo(2);
        assertThat(admin.getOverview().getTotalMotorcycles()).isEqualTo(4);
        assertThat(admin.getOverview().getTotalVehicles()).isEqualTo(6);
        assertThat(admin.getOverview().getAvailableVehicles()).isEqualTo(3);
        assertThat(admin.getOverview().getSoldCarsThisMonth()).isEqualTo(2);
        assertThat(admin.getOverview().getTotalEmployees()).isEqualTo(2);

        assertThat(admin.getRevenue().getTotalRevenue()).isEqualByComparingTo("16000");
        assertThat(admin.getRevenue().getMonthlyRevenue()).isEqualByComparingTo("16000");
        assertThat(admin.getRevenue().getAverageSalePrice()).isEqualByComparingTo("8000");
        assertThat(admin.getRevenue().getRevenueTrend()).hasSize(12);
        assertThat(admin.getRevenue().getRevenueTrend().get(LocalDate.now().getMonthValue() - 1).getSalesCount())
                .isEqualTo(2);

        AdminDashboardResponse.InventoryHealth health = admin.getInventory();
        assertThat(health.getTotalValue()).isEqualByComparingTo("112000");
        assertThat(health.getMotorcyclesByStatus()).containsEntry("AVAILABLE", 2L).containsEntry("MAINTENANCE", 1L);
        assertThat(health.getAgingInventory()).extracting(AdminDashboardResponse.AgingInventoryItem::getVehicleType)
                .containsExactly("MOTORCYCLE", "CAR"); // 120 days, then 90 days
        assertThat(health.getAvgAge()).isEqualTo((90 + 120 + 10) / 3.0, org.assertj.core.data.Offset.offset(0.01));

        assertThat(admin.getTopEmployees()).extracting(AdminDashboardResponse.EmployeePerformance::getEmployeeId)
                .containsExactlyInAnyOrder(e1.getId(), e2.getId());
    }

    @Test
    @DisplayName("sales: inventory summary, featured vehicles and the employee's own figures")
    void sales() {
        SalesDashboardResponse sales = dashboard.getSalesDashboard(e1.getId());

        assertThat(sales.getAvailableInventory().getTotalAvailable()).isEqualTo(3);
        assertThat(sales.getAvailableInventory().getByType()).containsEntry("CAR", 1L).containsEntry("MOTORCYCLE", 2L);
        assertThat(sales.getAvailableInventory().getNewArrivals()).isEqualTo(1);
        assertThat(sales.getAvailableInventory().getFeatured()).extracting(SalesDashboardResponse.FeaturedCar::getVehicleType)
                .containsExactly("CAR", "MOTORCYCLE", "MOTORCYCLE");
        assertThat(sales.getPersonalStats().getSalesThisMonth()).isEqualTo(1);
        assertThat(sales.getPerformance().getAvgSaleValue()).isEqualByComparingTo("10000");
    }

    @Test
    @DisplayName("inspector and store manager: motorcycle inspections, maintenance by location")
    void inspectorAndStoreManager() {
        InspectorDashboardResponse inspector = dashboard.getInspectorDashboard(e1.getId());
        assertThat(inspector.getVehicleStatus().getFailedInspections()).isEqualTo(1);
        assertThat(inspector.getVehicleStatus().getInMaintenance()).isEqualTo(1);
        assertThat(inspector.getPersonalStats().getTotalCompleted()).isEqualTo(2);
        assertThat(inspector.getPersonalStats().getCompletedThisMonth()).isEqualTo(1);
        assertThat(inspector.getPersonalStats().getPassRate()).isEqualTo(50.0);

        StoreManagerDashboardResponse manager = dashboard.getStoreManagerDashboard(e1.getId());
        assertThat(manager.getMaintenanceStatus().getVehiclesInMaintenance()).isEqualTo(1);
        assertThat(manager.getMaintenanceStatus().getByLocation()).containsEntry("Yard", 1L);
    }

    @Test
    @DisplayName("finance: profit per vehicle from sale price and purchase price")
    void finance() {
        FinanceDashboardResponse finance = dashboard.getFinanceDashboard(e1.getId());

        // (10 000 − 8 000) + (6 000 − 5 000) over 2 sales
        assertThat(finance.getProfitability().getAvgProfitPerVehicle()).isEqualByComparingTo("1500");
        assertThat(finance.getProfitability().getBestPerformingCategory()).isEqualTo("SEDAN");
        assertThat(finance.getProfitability().getVehicleProfitability()).hasSize(2);
    }

    @Test
    @DisplayName("inspector: vehicles without an inspection in the last year, in total and per location; own appointments")
    void inspectionQueue() {
        Motorcycle lapsed = moto(em.createQuery("FROM MotorcycleModel", MotorcycleModel.class).getSingleResult(),
                MotorcycleStatus.AVAILABLE, "5000", "4000", 500);
        persist(MotorcycleInspection.builder().motorcycle(lapsed).inspector(e1)
                .inspectionDate(LocalDate.now().minusDays(400)).overallCondition("GOOD").passed(true).build());
        inspectionEvent(e1, LocalDate.now().atTime(12, 0));
        inspectionEvent(e2, LocalDate.now().atTime(12, 0));
        inspectionEvent(e1, LocalDate.now().plusDays(20).atTime(12, 0));
        em.flush();
        em.clear();

        InspectorDashboardResponse inspector = dashboard.getInspectorDashboard(e1.getId());

        // the available car, two uninspected motorcycles in stock and the lapsed one (sold vehicles do not count)
        assertThat(inspector.getInspectionQueue().getPendingInspections()).isEqualTo(4);
        assertThat(inspector.getInspectionQueue().getOverdue()).isEqualTo(1);
        assertThat(inspector.getInspectionQueue().getScheduledToday()).isEqualTo(1);
        assertThat(inspector.getInspectionQueue().getScheduledThisWeek()).isEqualTo(1);
        assertThat(inspector.getLocationSummary())
                .extracting(InspectorDashboardResponse.LocationSummary::getLocationName,
                        InspectorDashboardResponse.LocationSummary::getPendingInspections)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("North", 1L),
                        org.assertj.core.groups.Tuple.tuple("Yard", 3L));
        assertThat(dashboard.getAdminDashboard(e1.getId()).getAlerts().getInspectionsDue()).isEqualTo(4);
    }

    private void inspectionEvent(Employee attendee, LocalDateTime at) {
        persist(com.wheelshiftpro.entity.Event.builder().type("INSPECTION").startTime(at)
                .attendees(new java.util.HashSet<>(Set.of(em.getReference(Employee.class, attendee.getId())))).build());
    }

    @Test
    @DisplayName("sales: own open leads due today or late, and up to Sunday")
    void followUps() {
        LocalDate today = LocalDate.now();
        LocalDate sunday = today.with(java.time.DayOfWeek.SUNDAY);
        lead(e1, com.wheelshiftpro.enums.InquiryStatus.OPEN, today);
        lead(e1, com.wheelshiftpro.enums.InquiryStatus.IN_PROGRESS, today.minusDays(3));
        lead(e1, com.wheelshiftpro.enums.InquiryStatus.OPEN, sunday);
        lead(e1, com.wheelshiftpro.enums.InquiryStatus.OPEN, sunday.plusDays(1));
        lead(e1, com.wheelshiftpro.enums.InquiryStatus.OPEN, null);
        lead(e1, com.wheelshiftpro.enums.InquiryStatus.CLOSED, today);
        lead(e2, com.wheelshiftpro.enums.InquiryStatus.OPEN, today);
        em.flush();
        em.clear();

        SalesDashboardResponse sales = dashboard.getSalesDashboard(e1.getId());

        assertThat(sales.getPipeline().getFollowUpToday()).isEqualTo(today.equals(sunday) ? 3 : 2);
        assertThat(sales.getPipeline().getFollowUpThisWeek()).isEqualTo(3);
        assertThat(sales.getQuickActions().getFollowUpsDue()).isEqualTo(sales.getPipeline().getFollowUpToday());
    }

    private void lead(Employee assignee, com.wheelshiftpro.enums.InquiryStatus status, LocalDate followUp) {
        persist(com.wheelshiftpro.entity.Inquiry.builder().client(em.getReference(Client.class, client.getId()))
                .assignedEmployee(em.getReference(Employee.class, assignee.getId())).status(status)
                .followUpDate(followUp).build());
    }

    @Test
    @DisplayName("store manager: turnover from purchase to sale, by category")
    void turnover() {
        StoreManagerDashboardResponse.LocationPerformance performance =
                dashboard.getStoreManagerDashboard(e1.getId()).getPerformance();

        assertThat(performance.getAvgTurnoverDays()).isEqualTo(130.0); // car 200 days, motorcycle 60 days
        assertThat(performance.getFastestMovingCategory()).isEqualTo("MOTORCYCLE");
        assertThat(performance.getSlowestMovingCategory()).isEqualTo("SEDAN");
    }

    @Test
    @DisplayName("finance: active reservations with an unpaid deposit")
    void unpaidDeposits() {
        deposit(com.wheelshiftpro.enums.ReservationStatus.CONFIRMED, "500", false);
        deposit(com.wheelshiftpro.enums.ReservationStatus.PENDING, "500", null);
        deposit(com.wheelshiftpro.enums.ReservationStatus.CONFIRMED, "500", true);
        deposit(com.wheelshiftpro.enums.ReservationStatus.CONFIRMED, null, false);
        deposit(com.wheelshiftpro.enums.ReservationStatus.CANCELLED, "500", false);
        em.flush();
        em.clear();

        assertThat(dashboard.getFinanceDashboard(e1.getId()).getAging().getPendingDeposits()).isEqualTo(2);
    }

    private void deposit(com.wheelshiftpro.enums.ReservationStatus status, String amount, Boolean paid) {
        persist(com.wheelshiftpro.entity.Reservation.builder().client(em.getReference(Client.class, client.getId()))
                .status(status).reservationDate(LocalDateTime.now()).expiryDate(LocalDateTime.now().plusDays(5))
                .depositAmount(amount == null ? null : new BigDecimal(amount)).depositPaid(paid).build());
    }

    @Test
    @DisplayName("purchase price, and the profit that reveals it, reach administrators only")
    void purchasePriceForAdministratorsOnly() {
        com.wheelshiftpro.security.RbacTestSupport.authenticate(
                com.wheelshiftpro.security.RbacTestSupport.employee(9L, com.wheelshiftpro.enums.rbac.RoleType.FINANCE));
        FinanceDashboardResponse finance = dashboard.getFinanceDashboard(e1.getId());
        assertThat(finance.getProfitability().getVehicleProfitability()).isNotEmpty().allSatisfy(v -> {
            assertThat(v.getPurchasePrice()).isNull();
            assertThat(v.getProfit()).isNull();
            assertThat(v.getMargin()).isNull();
            assertThat(v.getSellingPrice()).isNotNull();
        });

        com.wheelshiftpro.security.RbacTestSupport.authenticate(
                com.wheelshiftpro.security.RbacTestSupport.employee(1L, com.wheelshiftpro.enums.rbac.RoleType.ADMIN));
        assertThat(dashboard.getFinanceDashboard(e1.getId()).getProfitability().getVehicleProfitability())
                .allSatisfy(v -> assertThat(v.getPurchasePrice()).isNotNull());
        assertThat(dashboard.getAdminDashboard(e1.getId()).getInventory().getAgingInventory())
                .allSatisfy(v -> assertThat(v.getPurchasePrice()).isNotNull());
    }

    @Test
    @DisplayName("a location-scoped employee sees only the vehicles and sales of that location")
    void scoped() {
        onlyLocation(north.getId());

        AdminDashboardResponse admin = dashboard.getAdminDashboard(e1.getId());

        assertThat(admin.getOverview().getTotalCars()).isEqualTo(2);
        assertThat(admin.getOverview().getTotalMotorcycles()).isZero();
        assertThat(admin.getRevenue().getTotalRevenue()).isEqualByComparingTo("10000");
        assertThat(admin.getInventory().getTotalValue()).isEqualByComparingTo("100000");
        assertThat(admin.getInventory().getAgingInventory())
                .extracting(AdminDashboardResponse.AgingInventoryItem::getVehicleType).containsExactly("CAR");

        onlyLocation(yard.getId());
        SalesDashboardResponse sales = dashboard.getSalesDashboard(e2.getId());
        assertThat(sales.getAvailableInventory().getByType()).containsEntry("CAR", 0L).containsEntry("MOTORCYCLE", 2L);
    }

    @Test
    @DisplayName("the number of SQL statements does not grow with the number of sales")
    void boundedStatements() {
        addCarSales(10);
        long withFewSales = statementsForAllDashboards();

        addCarSales(60);
        long withManySales = statementsForAllDashboards();

        assertThat(withManySales).isEqualTo(withFewSales);
        assertThat(dashboard.getAdminDashboard(e1.getId()).getRevenue().getTotalRevenue())
                .isEqualByComparingTo("716000"); // 16 000 + 70 × 10 000
    }

    private long statementsForAllDashboards() {
        Statistics statistics = emf.unwrap(SessionFactory.class).getStatistics();
        em.clear();
        statistics.clear();
        dashboard.getAdminDashboard(e1.getId());
        dashboard.getSalesDashboard(e1.getId());
        dashboard.getInspectorDashboard(e1.getId());
        dashboard.getFinanceDashboard(e1.getId());
        dashboard.getStoreManagerDashboard(e1.getId());
        em.clear();
        return statistics.getPrepareStatementCount();
    }
}
