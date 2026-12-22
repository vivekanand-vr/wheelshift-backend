package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.security.PurchasePriceAccess;
import com.wheelshiftpro.enums.notifications.NotificationSeverity;
import com.wheelshiftpro.enums.notifications.NotificationChannel;

import org.springframework.beans.factory.ObjectProvider;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.dto.response.dashboard.*;
import com.wheelshiftpro.dto.response.dashboard.AdminDashboardResponse.*;
import com.wheelshiftpro.dto.response.dashboard.SalesDashboardResponse.*;
import com.wheelshiftpro.dto.response.dashboard.InspectorDashboardResponse.*;
import com.wheelshiftpro.dto.response.dashboard.FinanceDashboardResponse.*;
import com.wheelshiftpro.dto.response.dashboard.StoreManagerDashboardResponse.*;
import com.wheelshiftpro.entity.*;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.*;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.*;
import com.wheelshiftpro.service.DashboardService;
import com.wheelshiftpro.service.dashboard.DashboardQueries;
import com.wheelshiftpro.service.notifications.NotificationService;

import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import org.springframework.data.jpa.domain.Specification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Implementation of DashboardService for role-based dashboards
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class DashboardServiceImpl implements DashboardService {

    private final CarRepository carRepository;
    private final SaleRepository saleRepository;
    private final InquiryRepository inquiryRepository;
    private final ReservationRepository reservationRepository;
    private final EmployeeRepository employeeRepository;
    private final CarInspectionRepository carInspectionRepository;
    private final FinancialTransactionRepository financialTransactionRepository;
    private final TaskRepository taskRepository;
    private final NotificationService notificationService;
    private final DataScopeFilter dataScopeFilter;
    private final com.wheelshiftpro.repository.MotorcycleRepository motorcycleRepository;
    /** Every aggregate behind the figures (issue 032): computed by the database, scoped, bounded. */
    private final DashboardQueries queries;

    /**
     * This bean through its Spring proxy. {@code /dashboard/me} must call the role dashboards via the proxy,
     * otherwise {@code @Cacheable} is bypassed (self-invocation). An {@link ObjectProvider} (resolved on first use)
     * instead of {@code @Lazy}: it needs no Lombok configuration, and a bean that injects itself directly fails
     * with a circular reference.
     */
    private final ObjectProvider<DashboardService> self;

    /** Monthly sales target per salesperson; not configured (null) by default, so no target is reported. */
    @org.springframework.beans.factory.annotation.Value("${dashboard.sales.monthly-target:#{null}}")
    private Long salesMonthlyTarget;

    /** Purchase/repair budget for the finance dashboard; not configured (null) by default. */
    @org.springframework.beans.factory.annotation.Value("${dashboard.finance.total-budget:#{null}}")
    private BigDecimal financeTotalBudget;

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");

    @Override
    @Cacheable(value = "adminDashboard", key = "#employeeId")
    public AdminDashboardResponse getAdminDashboard(Long employeeId) {
        log.info("Fetching admin dashboard for employee: {}", employeeId);

        return AdminDashboardResponse.builder()
                .overview(buildOverviewStats())
                .revenue(buildRevenueMetrics())
                .inventory(buildInventoryHealth())
                .recentActivities(buildRecentActivities())
                .topEmployees(buildTopEmployees())
                .alerts(buildSystemAlerts())
                .notifications(buildNotificationsWidget(employeeId))
                .build();
    }

    @Override
    @Cacheable(value = "salesDashboard", key = "#employeeId")
    public SalesDashboardResponse getSalesDashboard(Long employeeId) {
        log.info("Fetching sales dashboard for employee: {}", employeeId);

        return SalesDashboardResponse.builder()
                .personalStats(buildSalesPersonalStats(employeeId))
                .pipeline(buildSalesPipeline(employeeId))
                .performance(buildSalesPerformance(employeeId))
                .quickActions(buildQuickActions(employeeId))
                .availableInventory(buildInventorySummary())
                .notifications(buildNotificationsWidget(employeeId))
                .build();
    }

    @Override
    @Cacheable(value = "inspectorDashboard", key = "#employeeId")
    public InspectorDashboardResponse getInspectorDashboard(Long employeeId) {
        log.info("Fetching inspector dashboard for employee: {}", employeeId);

        return InspectorDashboardResponse.builder()
                .inspectionQueue(buildInspectionQueue(employeeId))
                .personalStats(buildInspectorPersonalStats(employeeId))
                .vehicleStatus(buildVehicleStatus())
                .assignedTasks(buildAssignedTasks(employeeId))
                .locationSummary(buildLocationSummary())
                .recentInspections(buildRecentInspections(employeeId))
                .notifications(buildNotificationsWidget(employeeId))
                .build();
    }

    @Override
    @Cacheable(value = "financeDashboard", key = "#employeeId")
    public FinanceDashboardResponse getFinanceDashboard(Long employeeId) {
        log.info("Fetching finance dashboard for employee: {}", employeeId);

        return FinanceDashboardResponse.builder()
                .financialOverview(buildFinancialOverview())
                .transactions(buildTransactionSummary())
                .profitability(buildProfitability())
                .aging(buildAgingAnalysis())
                .budgetTracking(buildBudgetTracking())
                .notifications(buildNotificationsWidget(employeeId))
                .build();
    }

    @Override
    @Cacheable(value = "storeManagerDashboard", key = "#employeeId")
    public StoreManagerDashboardResponse getStoreManagerDashboard(Long employeeId) {
        log.info("Fetching store manager dashboard for employee: {}", employeeId);

        return StoreManagerDashboardResponse.builder()
                .locationOverview(buildLocationOverview())
                .vehicleDistribution(buildVehicleDistribution())
                .movements(buildMovementActivity())
                .capacityAlerts(buildCapacityAlerts())
                .maintenanceStatus(buildMaintenanceStatus())
                .performance(buildLocationPerformance())
                .notifications(buildNotificationsWidget(employeeId))
                .build();
    }

    @Override
    public CurrentUserDashboardResponse getDashboardForCurrentUser(Long employeeId) {
        log.info("Fetching dashboard for current user: {}", employeeId);

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));

        // Pick the highest-privilege role deterministically (RoleType is declared from
        // SUPER_ADMIN downwards); the roles collection is an unordered Set.
        RoleType roleType = employee.getRoles().stream()
                .map(Role::getName)
                .min(Comparator.naturalOrder())
                .orElseThrow(() -> new ResourceNotFoundException("Employee has no assigned roles"));

        log.info("Auto-detected role for employee {}: {}", employeeId, roleType);

        return switch (roleType) {
            case SUPER_ADMIN, ADMIN -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.ADMIN,
                    roleType, self.getObject().getAdminDashboard(employeeId));
            case SALES -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.SALES,
                    roleType, self.getObject().getSalesDashboard(employeeId));
            case INSPECTOR -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.INSPECTOR,
                    roleType, self.getObject().getInspectorDashboard(employeeId));
            case FINANCE -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.FINANCE,
                    roleType, self.getObject().getFinanceDashboard(employeeId));
            case STORE_MANAGER -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.STORE_MANAGER,
                    roleType, self.getObject().getStoreManagerDashboard(employeeId));
        };
    }

    private CurrentUserDashboardResponse currentUserDashboard(CurrentUserDashboardResponse.DashboardType type,
                                                              RoleType role, Object data) {
        return CurrentUserDashboardResponse.builder()
                .dashboardType(type)
                .role(role)
                .data(data)
                .build();
    }

    // ===== ADMIN DASHBOARD BUILDERS =====

    private OverviewStats buildOverviewStats() {
        long totalCars = carCount(null);
        long availableCars = carCount(CarStatus.AVAILABLE);
        long reservedCars = carCount(CarStatus.RESERVED);
        long totalMotorcycles = motorcycleCount(null);
        long availableMotorcycles = motorcycleCount(MotorcycleStatus.AVAILABLE);
        long reservedMotorcycles = motorcycleCount(MotorcycleStatus.RESERVED);
        long soldCarsThisMonth = countSalesThisMonth();
        long activeInquiries = inquiryCount(InquiryStatus.OPEN) +
                              inquiryCount(InquiryStatus.IN_PROGRESS);
        long activeReservations = reservationCount(ReservationStatus.CONFIRMED);
        long totalEmployees = employeeCount(null);
        long activeEmployees = employeeCount(EmployeeStatus.ACTIVE);

        return OverviewStats.builder()
                .totalCars(totalCars)
                .availableCars(availableCars)
                .reservedCars(reservedCars)
                .totalMotorcycles(totalMotorcycles)
                .availableMotorcycles(availableMotorcycles)
                .reservedMotorcycles(reservedMotorcycles)
                .totalVehicles(totalCars + totalMotorcycles)
                .availableVehicles(availableCars + availableMotorcycles)
                .reservedVehicles(reservedCars + reservedMotorcycles)
                .soldCarsThisMonth(soldCarsThisMonth)
                .activeInquiries(activeInquiries)
                .activeReservations(activeReservations)
                .totalEmployees(totalEmployees)
                .activeEmployees(activeEmployees)
                .build();
    }

    private RevenueMetrics buildRevenueMetrics() {
        LocalDate now = LocalDate.now();
        DashboardQueries.SaleTotals all = queries.saleTotals(sc(), null, null, null, true);
        DashboardQueries.SaleTotals month = queries.saleTotals(sc(), now.withDayOfMonth(1).atStartOfDay(),
                now.withDayOfMonth(1).plusMonths(1).atStartOfDay(), null, true);
        DashboardQueries.SaleTotals ytd = queries.saleTotals(sc(), now.withDayOfYear(1).atStartOfDay(),
                now.withDayOfYear(1).plusYears(1).atStartOfDay(), null, true);

        BigDecimal averageSalePrice = all.count() == 0 ? BigDecimal.ZERO :
                all.revenue().divide(BigDecimal.valueOf(all.count()), 2, RoundingMode.HALF_UP);

        return RevenueMetrics.builder()
                .totalRevenue(all.revenue())
                .monthlyRevenue(month.revenue())
                .ytdRevenue(ytd.revenue())
                .averageSalePrice(averageSalePrice)
                .revenueTrend(buildMonthlyRevenueTrend())
                .build();
    }

    private List<MonthlyRevenue> buildMonthlyRevenueTrend() {
        Map<Integer, DashboardQueries.SaleTotals> byMonth = queries.salesByMonth(sc(), LocalDate.now().getYear(), null);
        List<MonthlyRevenue> trend = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            DashboardQueries.SaleTotals totals = byMonth.getOrDefault(month, DashboardQueries.SaleTotals.EMPTY);
            trend.add(MonthlyRevenue.builder()
                    .month(month)
                    .monthName(java.time.Month.of(month).getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                    .revenue(totals.revenue())
                    .salesCount(totals.count())
                    .build());
        }
        return trend;
    }

    private InventoryHealth buildInventoryHealth() {
        Map<String, Long> byStatus = carCountsByStatus();
        Map<String, Long> motorcyclesByStatus = motorcycleCountsByStatus();

        BigDecimal totalValue = queries.availableValue(sc());

        return InventoryHealth.builder()
                .byStatus(byStatus)
                .motorcyclesByStatus(motorcyclesByStatus)
                .byType(inStockByType(byStatus, motorcyclesByStatus))
                .totalValue(totalValue)
                .avgAge(calculateAverageInventoryAge())
                .agingInventory(buildAgingInventory())
                .build();
    }

    /** The 10 oldest AVAILABLE vehicles (cars and motorcycles) bought more than 60 days ago. */
    private List<AgingInventoryItem> buildAgingInventory() {
        LocalDate cutoffDate = LocalDate.now().minusDays(60);

        List<AgingInventoryItem> items = new ArrayList<>();
        queries.agingCars(sc(), cutoffDate, 10).forEach(car -> items.add(AgingInventoryItem.builder()
                .vehicleType("CAR")
                .vehicleId(car.getId())
                .carId(car.getId())
                .vinNumber(car.getVinNumber())
                .make(car.getCarModel().getMake())
                .model(car.getCarModel().getModel())
                .year(car.getYear())
                .daysInInventory(calculateDaysInInventory(car.getPurchaseDate()))
                .purchasePrice(PurchasePriceAccess.redact(car.getPurchasePrice()))
                .build()));
        queries.agingMotorcycles(sc(), cutoffDate, 10).forEach(m -> items.add(AgingInventoryItem.builder()
                .vehicleType("MOTORCYCLE")
                .vehicleId(m.getId())
                .vinNumber(m.getVinNumber())
                .make(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getMake() : null)
                .model(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getModel() : null)
                .year(m.getManufactureYear())
                .daysInInventory(calculateDaysInInventory(m.getPurchaseDate()))
                .purchasePrice(PurchasePriceAccess.redact(m.getPurchasePrice()))
                .build()));
        return items.stream()
                .sorted(java.util.Comparator.comparing(AgingInventoryItem::getDaysInInventory,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .limit(10)
                .collect(Collectors.toList());
    }

    private List<ActivityLog> buildRecentActivities() {
        List<ActivityLog> activities = new ArrayList<>();

        // Recent sales
        List<Sale> recentSales = recentSales(PageRequest.of(0, 5));
        recentSales.forEach(sale -> activities.add(ActivityLog.builder()
                .id(sale.getId())
                .type("SALE")
                .description(String.format("%s %s sold",
                        sale.getMotorcycle() != null ? "Motorcycle" : "Car",
                        sale.getMotorcycle() != null ? sale.getMotorcycle().getVinNumber() : sale.getCar().getVinNumber()))
                .amount(sale.getSalePrice())
                .entityType("SALE")
                .entityId(sale.getId().toString())
                .timestamp(sale.getSaleDate().format(DATE_FORMATTER))
                .performedBy(sale.getEmployee().getName())
                .build()));

        // Sort by timestamp descending
        activities.sort((a1, a2) -> a2.getTimestamp().compareTo(a1.getTimestamp()));

        return activities.stream().limit(10).collect(Collectors.toList());
    }

    private List<EmployeePerformance> buildTopEmployees() {
        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        return queries.topSellers(sc(), startOfMonth, 5).stream()
                .map(e -> EmployeePerformance.builder()
                        .employeeId(e.employeeId())
                        .employeeName(e.name())
                        .position(e.position())
                        .salesCount(e.count())
                        .totalCommission(e.commission())
                        .totalRevenue(e.revenue())
                        .build())
                .collect(Collectors.toList());
    }

    private SystemAlerts buildSystemAlerts() {
        LocalDateTime threeDaysFromNow = LocalDateTime.now().plusDays(3);
        long expiringReservations = queries.reservationsExpiringBefore(sc(),
                ReservationStatus.CONFIRMED, threeDaysFromNow);

        long inspectionsDue = queries.requiringInspection(sc(), inspectionCutoff());

        // Check locations near capacity
        List<StorageLocation> locations = locations();
        long locationCapacityWarnings = locations.stream()
                .filter(loc -> {
                    double utilization = (double) loc.getCurrentVehicleCount() / loc.getTotalCapacity();
                    return utilization > 0.9;
                })
                .count();

        List<AlertDetail> details = new ArrayList<>();

        if (expiringReservations > 0) {
            details.add(AlertDetail.builder()
                    .type("EXPIRING_RESERVATIONS")
                    .severity(NotificationSeverity.WARN.name())
                    .message(expiringReservations + " reservation(s) expiring soon")
                    .entityType("RESERVATION")
                    .build());
        }

        return SystemAlerts.builder()
                .expiringReservations(expiringReservations)
                .inspectionsDue(inspectionsDue)
                .locationCapacityWarnings(locationCapacityWarnings)
                .details(details)
                .build();
    }

    // ===== SALES DASHBOARD BUILDERS =====

    private SalesDashboardResponse.PersonalStats buildSalesPersonalStats(Long employeeId) {
        long activeInquiries = inquiryRepository.countByAssignedEmployeeIdAndStatusIn(
                employeeId, List.of(InquiryStatus.OPEN, InquiryStatus.IN_PROGRESS));

        long convertedInquiries = inquiryRepository.countByAssignedEmployeeIdAndStatus(
                employeeId, InquiryStatus.RESPONDED);

        // Active reservations of "my clients": clients with an inquiry assigned to this employee
        long activeReservations = queries.activeReservationsOfClientsOf(sc(), employeeId);
        
        DashboardQueries.SaleTotals monthlySales = ownSalesThisMonth(employeeId);
        BigDecimal commissionEarned = monthlySales.commission();

        double conversionRate = (convertedInquiries + activeInquiries) > 0 ?
                (convertedInquiries * 100.0) / (convertedInquiries + activeInquiries) : 0.0;

        return SalesDashboardResponse.PersonalStats.builder()
                .activeInquiries(activeInquiries)
                .convertedInquiries(convertedInquiries)
                .activeReservations(activeReservations)
                .salesThisMonth(monthlySales.count())
                .commissionEarned(commissionEarned)
                .conversionRate(Math.round(conversionRate * 100.0) / 100.0)
                .build();
    }

    private SalesPipeline buildSalesPipeline(Long employeeId) {
        Map<String, Long> inquiriesByStatus = queries.assignedInquiriesByStatus(sc(), employeeId);

        LocalDate today = LocalDate.now();
        return SalesPipeline.builder()
                .inquiriesByStatus(inquiriesByStatus)
                .followUpToday(queries.followUpsDue(sc(), employeeId, today))
                .followUpThisWeek(queries.followUpsDue(sc(), employeeId, today.with(java.time.DayOfWeek.SUNDAY)))
                .build();
    }

    private PerformanceMetrics buildSalesPerformance(Long employeeId) {
        DashboardQueries.SaleTotals monthlySales = ownSalesThisMonth(employeeId);

        BigDecimal avgSaleValue = monthlySales.count() == 0 ? BigDecimal.ZERO :
                monthlySales.revenue().divide(BigDecimal.valueOf(monthlySales.count()), 2, RoundingMode.HALF_UP);

        return PerformanceMetrics.builder()
                .monthlySales(monthlySales.count())
                // Configured with dashboard.sales.monthly-target; null when no target is set
                .monthlyTarget(salesMonthlyTarget)
                .targetProgress(salesMonthlyTarget == null || salesMonthlyTarget <= 0 ? null
                        : Math.round(monthlySales.count() * 10000.0 / salesMonthlyTarget) / 100.0)
                .salesTrend(buildMonthlySalesTrend(employeeId))
                .avgSaleValue(avgSaleValue)
                .build();
    }

    /** The employee's own sales this month; a location scope still applies. */
    private DashboardQueries.SaleTotals ownSalesThisMonth(Long employeeId) {
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        return queries.saleTotals(sc(), startOfMonth.atStartOfDay(), null, employeeId, false);
    }

    private List<MonthlySalesData> buildMonthlySalesTrend(Long employeeId) {
        Map<Integer, DashboardQueries.SaleTotals> byMonth =
                queries.salesByMonth(sc(), LocalDate.now().getYear(), employeeId);
        List<MonthlySalesData> trend = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            DashboardQueries.SaleTotals totals = byMonth.getOrDefault(month, DashboardQueries.SaleTotals.EMPTY);
            trend.add(MonthlySalesData.builder()
                    .month(month)
                    .monthName(java.time.Month.of(month).getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                    .salesCount(totals.count())
                    .revenue(totals.revenue())
                    .build());
        }
        return trend;
    }

    private QuickActions buildQuickActions(Long employeeId) {
        long pendingResponses = inquiryRepository.countByAssignedEmployeeIdAndStatus(
                employeeId, InquiryStatus.OPEN);

        long followUpsDue = queries.followUpsDue(sc(), employeeId, LocalDate.now());

        LocalDateTime threeDaysFromNow = LocalDateTime.now().plusDays(3);
        // Scoped like every other figure (it used to count every reservation in the company)
        long expiringReservations = queries.reservationsExpiringBefore(sc(), ReservationStatus.CONFIRMED,
                threeDaysFromNow);

        return QuickActions.builder()
                .pendingResponses(pendingResponses)
                .followUpsDue(followUpsDue)
                .expiringReservations(expiringReservations)
                .items(new ArrayList<>())
                .build();
    }

    private InventorySummary buildInventorySummary() {
        long availableCars = carCount(CarStatus.AVAILABLE);
        long availableMotorcycles = motorcycleCount(MotorcycleStatus.AVAILABLE);

        LocalDate thirtyDaysAgo = LocalDate.now().minusDays(30);
        long newArrivals = queries.availableCarsBoughtSince(sc(), thirtyDaysAgo)
                + queries.availableMotorcyclesBoughtSince(sc(), thirtyDaysAgo);

        List<FeaturedCar> featured = new ArrayList<>();
        queries.availableCars(sc(), 5).forEach(car -> featured.add(FeaturedCar.builder()
                .vehicleType("CAR")
                .vehicleId(car.getId())
                .carId(car.getId())
                .vinNumber(car.getVinNumber())
                .make(car.getCarModel().getMake())
                .model(car.getCarModel().getModel())
                .year(car.getYear())
                .sellingPrice(car.getSellingPrice())
                .status(car.getStatus().name())
                .build()));
        if (featured.size() < 5) {
            queries.availableMotorcycles(sc(), 5 - featured.size()).forEach(m -> featured.add(FeaturedCar.builder()
                    .vehicleType("MOTORCYCLE")
                    .vehicleId(m.getId())
                    .vinNumber(m.getVinNumber())
                    .make(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getMake() : null)
                    .model(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getModel() : null)
                    .year(m.getManufactureYear())
                    .sellingPrice(m.getSellingPrice())
                    .status(m.getStatus().name())
                    .build()));
        }

        Map<String, Long> byType = new LinkedHashMap<>();
        byType.put("CAR", availableCars);
        byType.put("MOTORCYCLE", availableMotorcycles);

        return InventorySummary.builder()
                .totalAvailable(availableCars + availableMotorcycles)
                .byType(byType)
                .newArrivals(newArrivals)
                .featured(featured)
                .build();
    }

    // ===== INSPECTOR DASHBOARD BUILDERS =====

    /**
     * Pending = vehicles in stock with no inspection in the last year; overdue = those of them that were inspected
     * before. Scheduled = INSPECTION calendar events the employee attends.
     */
    private InspectionQueue buildInspectionQueue(Long employeeId) {
        LocalDate today = LocalDate.now();
        LocalDate monday = today.with(java.time.DayOfWeek.MONDAY);
        return InspectionQueue.builder()
                .pendingInspections(queries.requiringInspection(sc(), inspectionCutoff()))
                .scheduledToday(queries.inspectionEventsOf(employeeId, today.atStartOfDay(),
                        today.plusDays(1).atStartOfDay()))
                .scheduledThisWeek(queries.inspectionEventsOf(employeeId, monday.atStartOfDay(),
                        monday.plusWeeks(1).atStartOfDay()))
                .overdue(queries.lapsedInspections(sc(), inspectionCutoff()))
                .build();
    }

    /** Vehicles in stock are inspected once a year (same rule as GET /car-inspections/requiring-inspection). */
    private static LocalDate inspectionCutoff() {
        return LocalDate.now().minusDays(365);
    }

    /**
     * The employee's own inspections (cars via inspector_id since V38, motorcycles via inspector_id). Inspection
     * duration is not recorded, so avgInspectionTime stays null.
     */
    private InspectorDashboardResponse.PersonalStats buildInspectorPersonalStats(Long employeeId) {
        if (employeeId == null) {
            return InspectorDashboardResponse.PersonalStats.builder().build();
        }
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        DashboardQueries.InspectionStats cars = queries.carInspectionStats(sc(), employeeId, startOfMonth);
        DashboardQueries.InspectionStats motorcycles = queries.motorcycleInspectionStats(sc(), employeeId, startOfMonth);

        long withResult = cars.withResult() + motorcycles.withResult();
        long passed = cars.passed() + motorcycles.passed();
        long withCost = cars.withCost() + motorcycles.withCost();
        BigDecimal costSum = cars.costSum().add(motorcycles.costSum());

        return InspectorDashboardResponse.PersonalStats.builder()
                .completedThisMonth(cars.thisMonth() + motorcycles.thisMonth())
                .totalCompleted(cars.total() + motorcycles.total())
                .passRate(withResult == 0 ? null : Math.round(passed * 10000.0 / withResult) / 100.0)
                .avgInspectionTime(null)
                .avgRepairCost(withCost == 0 ? null
                        : costSum.divide(BigDecimal.valueOf(withCost), 2, java.math.RoundingMode.HALF_UP))
                .build();
    }

    private InspectorDashboardResponse.VehicleStatus buildVehicleStatus() {
        long needingInspection = queries.requiringInspection(sc(), inspectionCutoff());
        long failedInspections = queries.failedInspections(sc());
        long inMaintenance = carCount(CarStatus.MAINTENANCE) + motorcycleCount(MotorcycleStatus.MAINTENANCE);

        return InspectorDashboardResponse.VehicleStatus.builder()
                .needingInspection(needingInspection)
                .failedInspections(failedInspections)
                .inMaintenance(inMaintenance)
                .build();
    }

    private AssignedTasks buildAssignedTasks(Long employeeId) {
        List<Task> tasks = taskRepository.findByAssigneeId(employeeId, PageRequest.of(0, 100)).getContent();

        long highPriority = tasks.stream()
                .filter(t -> t.getPriority() == TaskPriority.HIGH)
                .count();

        LocalDate today = LocalDate.now();
        long dueToday = tasks.stream()
                .filter(t -> t.getDueDate() != null && 
                            t.getDueDate().toLocalDate().equals(today))
                .count();

        return AssignedTasks.builder()
                .total((long) tasks.size())
                .highPriority(highPriority)
                .dueToday(dueToday)
                .build();
    }

    private List<InspectorDashboardResponse.LocationSummary> buildLocationSummary() {
        Map<Long, Long> pending = queries.requiringInspectionByLocation(sc(), inspectionCutoff());
        return locations().stream()
                .map(location -> InspectorDashboardResponse.LocationSummary.builder()
                        .locationId(location.getId())
                        .locationName(location.getName())
                        .vehicleCount((long) location.getCurrentVehicleCount())
                        .pendingInspections(pending.getOrDefault(location.getId(), 0L))
                        .build())
                .collect(Collectors.toList());
    }

    private List<RecentInspection> buildRecentInspections(Long employeeId) {
        Pageable pageable = PageRequest.of(0, 10);
        return recentInspections(pageable).stream()
                .map(inspection -> RecentInspection.builder()
                        .inspectionId(inspection.getId())
                        .carId(inspection.getCar().getId())
                        .vinNumber(inspection.getCar().getVinNumber())
                        .make(inspection.getCar().getCarModel().getMake())
                        .model(inspection.getCar().getCarModel().getModel())
                        .inspectionDate(inspection.getInspectionDate().toString())
                        .inspectionPass(inspection.getInspectionPass())
                        .estimatedRepairCost(inspection.getEstimatedRepairCost())
                        .build())
                .collect(Collectors.toList());
    }

    // ===== FINANCE DASHBOARD BUILDERS =====

    private FinancialOverview buildFinancialOverview() {
        Map<TransactionType, BigDecimal> byType = queries.amountByTransactionType(sc());
        BigDecimal totalRevenue = byType.getOrDefault(TransactionType.SALE, BigDecimal.ZERO);
        BigDecimal totalExpenses = expenses(byType);

        BigDecimal netProfit = totalRevenue.subtract(totalExpenses);

        double profitMargin = totalRevenue.compareTo(BigDecimal.ZERO) == 0 ? 0.0 :
                netProfit.divide(totalRevenue, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100))
                        .doubleValue();

        return FinancialOverview.builder()
                .totalRevenue(totalRevenue)
                .totalExpenses(totalExpenses)
                .netProfit(netProfit)
                .profitMargin(Math.round(profitMargin * 100.0) / 100.0)
                .cashFlow(netProfit)
                .build();
    }

    /** Purchases and repairs. */
    private static BigDecimal expenses(Map<TransactionType, BigDecimal> byType) {
        return byType.getOrDefault(TransactionType.PURCHASE, BigDecimal.ZERO)
                .add(byType.getOrDefault(TransactionType.REPAIR, BigDecimal.ZERO));
    }

    private TransactionSummary buildTransactionSummary() {
        // Not available: ledger rows have no status, so nothing is "pending"
        Long pendingCount = null;
        BigDecimal pendingAmount = null;

        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        long completedThisMonth = queries.transactionsSince(sc(), startOfMonth.atStartOfDay());

        // The 5 latest transactions within the caller's data scope (vehicle location)
        Specification<FinancialTransaction> visibleTransactions = scope()
                .map(FinancialTransactionServiceImpl::scopeSpec)
                .orElse(ScopeSpecifications.all());
        List<RecentTransaction> recentTransactions = financialTransactionRepository
                .findAll(visibleTransactions, PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "transactionDate")))
                .stream()
                .map(transaction -> RecentTransaction.builder()
                        .transactionId(transaction.getId())
                        .transactionType(transaction.getTransactionType().name())
                        .amount(transaction.getAmount())
                        .transactionDate(transaction.getTransactionDate().format(DATE_FORMATTER))
                        .description(transaction.getDescription())
                        .build())
                .collect(Collectors.toList());

        return TransactionSummary.builder()
                .pendingCount(pendingCount)
                .pendingAmount(pendingAmount)
                .completedThisMonth(completedThisMonth)
                .recentTransactions(recentTransactions)
                .build();
    }

    private Profitability buildProfitability() {
        DashboardQueries.ProfitTotals totals = queries.profitTotals(sc());
        BigDecimal totalProfit = totals.revenue().subtract(totals.purchaseCost());
        BigDecimal avgProfitPerVehicle = totals.count() == 0 ? BigDecimal.ZERO :
                totalProfit.divide(BigDecimal.valueOf(totals.count()), 2, RoundingMode.HALF_UP);

        List<VehicleProfitability> vehicleProfitability = new ArrayList<>();
        for (Sale sale : queries.firstSales(sc(), 10)) {
            Car car = sale.getCar();
            Motorcycle motorcycle = sale.getMotorcycle();
            BigDecimal vehiclePurchasePrice = car != null ? car.getPurchasePrice()
                    : motorcycle != null ? motorcycle.getPurchasePrice() : null;
            BigDecimal purchasePrice = vehiclePurchasePrice != null ? vehiclePurchasePrice : BigDecimal.ZERO;
            BigDecimal sellingPrice = sale.getSalePrice();
            BigDecimal profit = sellingPrice.subtract(purchasePrice);
            double margin = purchasePrice.compareTo(BigDecimal.ZERO) == 0 ? 0.0 :
                    profit.divide(sellingPrice, 4, RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100))
                            .doubleValue();
            vehicleProfitability.add(VehicleProfitability.builder()
                    .carId(car != null ? car.getId() : motorcycle != null ? motorcycle.getId() : null)
                    .vehicleType(car != null ? "CAR" : "MOTORCYCLE")
                    .vinNumber(car != null ? car.getVinNumber() : motorcycle != null ? motorcycle.getVinNumber() : null)
                    .make(car != null ? car.getCarModel().getMake()
                            : motorcycle != null ? motorcycle.getMotorcycleModel().getMake() : null)
                    .model(car != null ? car.getCarModel().getModel()
                            : motorcycle != null ? motorcycle.getMotorcycleModel().getModel() : null)
                    // Profit and margin next to the selling price give the purchase price away: administrators only
                    .purchasePrice(PurchasePriceAccess.redact(purchasePrice))
                    .sellingPrice(sellingPrice)
                    .profit(PurchasePriceAccess.redact(profit))
                    .margin(PurchasePriceAccess.redact(Math.round(margin * 100.0) / 100.0))
                    .build());
        }

        return Profitability.builder()
                .avgProfitPerVehicle(avgProfitPerVehicle)
                // Average margin over sales whose purchase price is known; null without such sales
                .avgMargin(totals.avgMargin() == null ? null : Math.round(totals.avgMargin() * 100.0) / 100.0)
                // Car body type with the highest total profit; null without car sales
                .bestPerformingCategory(queries.bestBodyType(sc()))
                .vehicleProfitability(vehicleProfitability)
                .build();
    }

    /** Overdue figures are not available: payments have no due dates. */
    private AgingAnalysis buildAgingAnalysis() {
        return AgingAnalysis.builder()
                .overduePayments(null)
                .overdueAmount(null)
                .pendingDeposits(queries.unpaidDeposits(sc()))
                .build();
    }

    /** Spending is real; budget, remaining and utilisation need dashboard.finance.total-budget (else null). */
    private BudgetTracking buildBudgetTracking() {
        BigDecimal totalBudget = financeTotalBudget;

        BigDecimal spent = expenses(queries.amountByTransactionType(sc()));

        if (totalBudget == null || totalBudget.compareTo(BigDecimal.ZERO) <= 0) {
            return BudgetTracking.builder()
                    .totalBudget(null)
                    .spent(spent)
                    .remaining(null)
                    .utilizationRate(null)
                    .build();
        }
        double utilizationRate = spent.divide(totalBudget, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .doubleValue();
        return BudgetTracking.builder()
                .totalBudget(totalBudget)
                .spent(spent)
                .remaining(totalBudget.subtract(spent))
                .utilizationRate(Math.round(utilizationRate * 100.0) / 100.0)
                .build();
    }

    // ===== STORE MANAGER DASHBOARD BUILDERS =====

    private LocationOverview buildLocationOverview() {
        List<StorageLocation> locations = locations();

        long totalLocations = locations.size();
        // Locations are not assigned to managers; "managed" = the locations in the employee's data scope
        long managedLocations = totalLocations;

        long totalCapacity = locations.stream()
                .mapToLong(StorageLocation::getTotalCapacity)
                .sum();

        long currentOccupancy = locations.stream()
                .mapToLong(StorageLocation::getCurrentVehicleCount)
                .sum();

        double utilizationRate = totalCapacity == 0 ? 0.0 :
                (currentOccupancy * 100.0) / totalCapacity;

        return LocationOverview.builder()
                .totalLocations(totalLocations)
                .managedLocations(managedLocations)
                .totalCapacity(totalCapacity)
                .currentOccupancy(currentOccupancy)
                .utilizationRate(Math.round(utilizationRate * 100.0) / 100.0)
                .build();
    }

    private VehicleDistribution buildVehicleDistribution() {
        List<StorageLocation> locations = locations();
        Map<String, Long> byLocation = locations.stream()
                .collect(Collectors.toMap(
                        StorageLocation::getName,
                        loc -> (long) loc.getCurrentVehicleCount()
                ));

        Map<String, Long> byStatus = carCountsByStatus();
        Map<String, Long> motorcyclesByStatus = motorcycleCountsByStatus();

        return VehicleDistribution.builder()
                .byLocation(byLocation)
                .byStatus(byStatus)
                .motorcyclesByStatus(motorcyclesByStatus)
                .byType(inStockByType(byStatus, motorcyclesByStatus))
                .build();
    }

    /** Vehicle movements (cars and motorcycles) of vehicles the employee may see, from the movement tables. */
    private MovementActivity buildMovementActivity() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime startOfToday = LocalDate.now().atStartOfDay();
        LocalDateTime startOfWeek = LocalDate.now().with(java.time.DayOfWeek.MONDAY).atStartOfDay();
        LocalDateTime since = now.minusDays(30);

        List<RecentMovement> recent = new ArrayList<>();
        queries.recentCarMovements(sc(), since, 5).forEach(m -> recent.add(recentMovement(m.getId(), "CAR",
                m.getCar() != null ? m.getCar().getId() : null,
                m.getCar() != null ? m.getCar().getVinNumber() : null, m.getFromLocation(), m.getToLocation(),
                m.getMovedAt(), m.getMovedBy())));
        queries.recentMotorcycleMovements(sc(), since, 5).forEach(m -> recent.add(recentMovement(m.getId(), "MOTORCYCLE",
                m.getMotorcycle() != null ? m.getMotorcycle().getId() : null,
                m.getMotorcycle() != null ? m.getMotorcycle().getVinNumber() : null, m.getFromLocation(),
                m.getToLocation(), m.getMovedAt(), m.getMovedBy())));

        long today = queries.carMovementsSince(sc(), startOfToday) + queries.motorcycleMovementsSince(sc(), startOfToday);
        long thisWeek = queries.carMovementsSince(sc(), startOfWeek) + queries.motorcycleMovementsSince(sc(), startOfWeek);

        return MovementActivity.builder()
                .todayMovements(today)
                .thisWeekMovements(thisWeek)
                .pendingTransfers(null) // not available: moves are immediate, there are no pending transfers
                .recentMovements(recent.stream()
                        .sorted(Comparator.comparing(RecentMovement::getMovedAt,
                                Comparator.nullsLast(Comparator.<String>naturalOrder())).reversed())
                        .limit(5)
                        .collect(Collectors.toList()))
                .build();
    }

    private RecentMovement recentMovement(Long id, String vehicleType, Long vehicleId, String vin,
                                          StorageLocation from, StorageLocation to, LocalDateTime movedAt,
                                          Employee movedBy) {
        return RecentMovement.builder()
                .movementId(id)
                .vehicleType(vehicleType)
                .vehicleId(vehicleId)
                .carId("CAR".equals(vehicleType) ? vehicleId : null)
                .vinNumber(vin)
                .fromLocation(from != null ? from.getName() : null)
                .toLocation(to != null ? to.getName() : null)
                .movedAt(movedAt != null ? movedAt.format(DATE_FORMATTER) : null)
                .movedBy(movedBy != null ? movedBy.getName() : null)
                .build();
    }

    private CapacityAlerts buildCapacityAlerts() {
        List<StorageLocation> locations = locations();

        long nearFullLocations = locations.stream()
                .filter(loc -> {
                    double utilization = (double) loc.getCurrentVehicleCount() / loc.getTotalCapacity();
                    return utilization > 0.85;
                })
                .count();

        long underutilizedLocations = locations.stream()
                .filter(loc -> {
                    double utilization = (double) loc.getCurrentVehicleCount() / loc.getTotalCapacity();
                    return utilization < 0.3;
                })
                .count();

        List<CapacityRecommendation> recommendations = locations.stream()
                .filter(loc -> {
                    double utilization = (double) loc.getCurrentVehicleCount() / loc.getTotalCapacity();
                    return utilization > 0.85 || utilization < 0.3;
                })
                .map(loc -> {
                    double utilization = (double) loc.getCurrentVehicleCount() / loc.getTotalCapacity();
                    String type = utilization > 0.85 ? "NEAR_FULL" : "UNDERUTILIZED";
                    String message = utilization > 0.85 ?
                            "Location is near capacity" :
                            "Location has excess capacity";

                    return CapacityRecommendation.builder()
                            .type(type)
                            .locationName(loc.getName())
                            .message(message)
                            .currentOccupancy((long) loc.getCurrentVehicleCount())
                            .capacity((long) loc.getTotalCapacity())
                            .build();
                })
                .collect(Collectors.toList());

        return CapacityAlerts.builder()
                .nearFullLocations(nearFullLocations)
                .underutilizedLocations(underutilizedLocations)
                .recommendations(recommendations)
                .build();
    }

    private MaintenanceStatus buildMaintenanceStatus() {
        long vehiclesInMaintenance = carCount(CarStatus.MAINTENANCE) + motorcycleCount(MotorcycleStatus.MAINTENANCE);
        return MaintenanceStatus.builder()
                .vehiclesInMaintenance(vehiclesInMaintenance)
                // Vehicles (cars and motorcycles) in maintenance per storage location ("Unassigned" without one)
                .byLocation(queries.maintenanceByLocation(sc()))
                .avgMaintenanceTime(null) // not available: maintenance start/end is not recorded
                .build();
    }

    /** From the sales of the last 12 months; null without sales, categories need at least two to compare. */
    private LocationPerformance buildLocationPerformance() {
        DashboardQueries.Turnover turnover = queries.turnover(sc(), LocalDate.now().minusYears(1).atStartOfDay());
        return LocationPerformance.builder()
                .avgTurnoverDays(turnover.avgDays() == null ? null : Math.round(turnover.avgDays() * 10.0) / 10.0)
                .fastestMovingCategory(turnover.fastestCategory())
                .slowestMovingCategory(turnover.slowestCategory())
                .build();
    }

    // ===== COMMON BUILDERS =====

    private NotificationsWidget buildNotificationsWidget(Long employeeId) {
        try {
            Pageable pageable = PageRequest.of(0, 5);
            // IN_APP is the channel the bell shows; a null channel matched nothing (channel = NULL)
            long unreadCount = notificationService.getUnreadCount(RecipientType.EMPLOYEE, employeeId,
                    NotificationChannel.IN_APP);

            List<NotificationItem> recent = notificationService
                    .getNotificationsForRecipient(RecipientType.EMPLOYEE, employeeId, NotificationChannel.IN_APP, pageable)
                    .getContent()
                    .stream()
                    .map(jobResponse -> NotificationItem.builder()
                            .id(jobResponse.getId())
                            .type(jobResponse.getEventType() != null ? jobResponse.getEventType().name() : "NOTIFICATION")
                            .subject(jobResponse.getTitle() != null ? jobResponse.getTitle() : "Notification")
                            .body(jobResponse.getMessage() != null ? jobResponse.getMessage() : "")
                            .entityType(jobResponse.getEntityType() != null ? jobResponse.getEntityType() : "")
                            .entityId(jobResponse.getEntityId() != null ? jobResponse.getEntityId().toString() : null)
                            .severity((jobResponse.getSeverity() != null
                                    ? jobResponse.getSeverity() : NotificationSeverity.INFO).name())
                            .createdAt(jobResponse.getCreatedAt() != null ? 
                                    jobResponse.getCreatedAt().format(DATE_FORMATTER) : "")
                            .isRead(jobResponse.getReadAt() != null)
                            .build())
                    .collect(Collectors.toList());

            return NotificationsWidget.builder()
                    .unreadCount(unreadCount)
                    .recent(recent)
                    .build();
        } catch (Exception e) {
            log.warn("Failed to fetch notifications for employee {}: {}", employeeId, e.getMessage());
            return NotificationsWidget.builder()
                    .unreadCount(0L)
                    .recent(new ArrayList<>())
                    .build();
        }
    }

    // ===== HELPER METHODS =====

    private long countSalesThisMonth() {
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        return queries.saleTotals(sc(), startOfMonth.atStartOfDay(), null, null, true).count();
    }

    /** Average days in inventory of AVAILABLE cars and motorcycles with a purchase date. */
    private Double calculateAverageInventoryAge() {
        long vehicles = 0;
        long totalDays = 0;
        for (Map.Entry<LocalDate, Long> e : queries.availablePurchaseDates(sc()).entrySet()) {
            vehicles += e.getValue();
            totalDays += (long) calculateDaysInInventory(e.getKey()) * e.getValue();
        }
        double avg = vehicles == 0 ? 0.0 : (double) totalDays / vehicles;
        return Math.round(avg * 100.0) / 100.0;
    }

    private int calculateDaysInInventory(LocalDate purchaseDate) {
        if (purchaseDate == null) return 0;
        return (int) java.time.temporal.ChronoUnit.DAYS.between(purchaseDate, LocalDate.now());
    }

    // ===== DATA SCOPE =====
    // Dashboards show only what the employee may see: every widget reads through these helpers, which use
    // the plain repository queries for unrestricted employees and the modules' scope rules otherwise.
    // Dashboards are cached per employee, so a scoped employee never sees anyone else's figures.

    private Optional<ScopeContext> scope() {
        return dataScopeFilter.restriction();
    }

    private List<Sale> recentSales(Pageable pageable) {
        return scope().map(s -> saleRepository.findAll(SaleServiceImpl.scopeSpec(s), pageable).getContent())
                .orElseGet(() -> saleRepository.findAll(pageable).getContent());
    }

    private List<CarInspection> recentInspections(Pageable pageable) {
        return scope().map(s -> carInspectionRepository.findAll(CarInspectionServiceImpl.scopeSpec(s), pageable).getContent())
                .orElseGet(() -> carInspectionRepository.findAll(pageable).getContent());
    }

    private List<StorageLocation> locations() {
        return queries.locations(sc());
    }

    /** The caller's data scope, or null when unrestricted. */
    private ScopeContext sc() {
        return scope().orElse(null);
    }

    /** @param status null counts every car */
    private long carCount(CarStatus status) {
        Optional<ScopeContext> scope = scope().filter(ScopeContext::restrictsLocation);
        if (scope.isEmpty()) {
            return status == null ? carRepository.count() : carRepository.countByStatus(status);
        }
        Specification<Car> spec = ScopeSpecifications.vehicles(scope.get());
        if (status != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));
        }
        return carRepository.count(spec);
    }

    private Map<String, Long> carCountsByStatus() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (CarStatus status : CarStatus.values()) {
            byStatus.put(status.name(), carCount(status));
        }
        return byStatus;
    }

    private Map<String, Long> motorcycleCountsByStatus() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (MotorcycleStatus status : MotorcycleStatus.values()) {
            byStatus.put(status.name(), motorcycleCount(status));
        }
        return byStatus;
    }

    /** Vehicles in stock per type: cars not SOLD, motorcycles not SOLD or EXPORTED. */
    private static Map<String, Long> inStockByType(Map<String, Long> carsByStatus, Map<String, Long> motorcyclesByStatus) {
        Map<String, Long> byType = new LinkedHashMap<>();
        byType.put("CAR", carsByStatus.entrySet().stream()
                .filter(e -> !e.getKey().equals(CarStatus.SOLD.name()))
                .mapToLong(Map.Entry::getValue).sum());
        byType.put("MOTORCYCLE", motorcyclesByStatus.entrySet().stream()
                .filter(e -> !e.getKey().equals(MotorcycleStatus.SOLD.name())
                        && !e.getKey().equals(MotorcycleStatus.EXPORTED.name()))
                .mapToLong(Map.Entry::getValue).sum());
        return byType;
    }

    /** @param status null counts every motorcycle; location-scoped like cars */
    private long motorcycleCount(MotorcycleStatus status) {
        Optional<ScopeContext> scope = scope().filter(ScopeContext::restrictsLocation);
        if (scope.isEmpty()) {
            if (status == null) {
                return motorcycleRepository.count();
            }
            Long count = motorcycleRepository.countByStatus(status);
            return count != null ? count : 0L;
        }
        Specification<Motorcycle> spec = ScopeSpecifications.vehicles(scope.get());
        if (status != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));
        }
        return motorcycleRepository.count(spec);
    }

    private long inquiryCount(InquiryStatus status) {
        return scope().map(s -> inquiryRepository.count(InquiryServiceImpl.scopeSpec(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))))
                .orElseGet(() -> inquiryRepository.countByStatus(status));
    }

    private long reservationCount(ReservationStatus status) {
        return scope().map(s -> reservationRepository.count(ReservationServiceImpl.scopeSpec(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))))
                .orElseGet(() -> reservationRepository.countByStatus(status));
    }

    /** @param status null counts every employee; the directory follows DEPARTMENT scope */
    private long employeeCount(EmployeeStatus status) {
        return queries.employeeCount(sc(), status);
    }
}
