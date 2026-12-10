package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.enums.notifications.NotificationChannel;

import org.springframework.context.annotation.Lazy;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final StorageLocationRepository storageLocationRepository;
    private final TaskRepository taskRepository;
    private final NotificationService notificationService;
    private final DataScopeFilter dataScopeFilter;
    private final CarMovementRepository carMovementRepository;
    private final MotorcycleMovementRepository motorcycleMovementRepository;
    private final com.wheelshiftpro.repository.MotorcycleRepository motorcycleRepository;
    private final com.wheelshiftpro.repository.MotorcycleInspectionRepository motorcycleInspectionRepository;

    /** Monthly sales target per salesperson; not configured (null) by default, so no target is reported. */
    @org.springframework.beans.factory.annotation.Value("${dashboard.sales.monthly-target:#{null}}")
    private Long salesMonthlyTarget;

    /** Purchase/repair budget for the finance dashboard; not configured (null) by default. */
    @org.springframework.beans.factory.annotation.Value("${dashboard.finance.total-budget:#{null}}")
    private BigDecimal financeTotalBudget;

    /**
     * This bean through its Spring proxy. {@code /dashboard/me} must call the role dashboards via the proxy,
     * otherwise {@code @Cacheable} is bypassed (self-invocation).
     */
    @Autowired
    @Lazy
    private DashboardService self;
    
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
                .inspectionQueue(buildInspectionQueue())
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
                    roleType, self.getAdminDashboard(employeeId));
            case SALES -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.SALES,
                    roleType, self.getSalesDashboard(employeeId));
            case INSPECTOR -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.INSPECTOR,
                    roleType, self.getInspectorDashboard(employeeId));
            case FINANCE -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.FINANCE,
                    roleType, self.getFinanceDashboard(employeeId));
            case STORE_MANAGER -> currentUserDashboard(CurrentUserDashboardResponse.DashboardType.STORE_MANAGER,
                    roleType, self.getStoreManagerDashboard(employeeId));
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
        List<Sale> allSales = sales();
        
        BigDecimal totalRevenue = allSales.stream()
                .map(Sale::getSalePrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
        LocalDate now = LocalDate.now();
        BigDecimal monthlyRevenue = allSales.stream()
                .filter(s -> s.getSaleDate().toLocalDate().getMonth() == now.getMonth() &&
                            s.getSaleDate().toLocalDate().getYear() == now.getYear())
                .map(Sale::getSalePrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
        BigDecimal ytdRevenue = allSales.stream()
                .filter(s -> s.getSaleDate().toLocalDate().getYear() == now.getYear())
                .map(Sale::getSalePrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
        BigDecimal averageSalePrice = allSales.isEmpty() ? BigDecimal.ZERO :
                totalRevenue.divide(BigDecimal.valueOf(allSales.size()), 2, RoundingMode.HALF_UP);
        
        List<MonthlyRevenue> revenueTrend = buildMonthlyRevenueTrend();
        
        return RevenueMetrics.builder()
                .totalRevenue(totalRevenue)
                .monthlyRevenue(monthlyRevenue)
                .ytdRevenue(ytdRevenue)
                .averageSalePrice(averageSalePrice)
                .revenueTrend(revenueTrend)
                .build();
    }
    
    private List<MonthlyRevenue> buildMonthlyRevenueTrend() {
        LocalDate now = LocalDate.now();
        List<Sale> ytdSales = sales().stream()
                .filter(s -> s.getSaleDate().toLocalDate().getYear() == now.getYear())
                .collect(Collectors.toList());
        
        Map<Integer, List<Sale>> salesByMonth = ytdSales.stream()
                .collect(Collectors.groupingBy(s -> s.getSaleDate().toLocalDate().getMonthValue()));
        
        List<MonthlyRevenue> trend = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            List<Sale> monthSales = salesByMonth.getOrDefault(month, Collections.emptyList());
            BigDecimal revenue = monthSales.stream()
                    .map(Sale::getSalePrice)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            
            trend.add(MonthlyRevenue.builder()
                    .month(month)
                    .monthName(java.time.Month.of(month).getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                    .revenue(revenue)
                    .salesCount((long) monthSales.size())
                    .build());
        }
        
        return trend;
    }
    
    private InventoryHealth buildInventoryHealth() {
        Map<String, Long> byStatus = carCountsByStatus();
        Map<String, Long> motorcyclesByStatus = motorcycleCountsByStatus();

        BigDecimal totalValue = java.util.stream.Stream.concat(
                        carsByStatus(CarStatus.AVAILABLE).stream().map(Car::getSellingPrice),
                        motorcyclesByStatus(MotorcycleStatus.AVAILABLE).stream().map(Motorcycle::getSellingPrice))
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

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
        Pageable pageable = PageRequest.of(0, 10);

        List<AgingInventoryItem> items = new ArrayList<>();
        agingCars(CarStatus.AVAILABLE, cutoffDate, pageable).forEach(car -> items.add(AgingInventoryItem.builder()
                .vehicleType("CAR")
                .vehicleId(car.getId())
                .carId(car.getId())
                .vinNumber(car.getVinNumber())
                .make(car.getCarModel().getMake())
                .model(car.getCarModel().getModel())
                .year(car.getYear())
                .daysInInventory(calculateDaysInInventory(car.getPurchaseDate()))
                .purchasePrice(car.getPurchasePrice())
                .build()));
        motorcyclesByStatus(MotorcycleStatus.AVAILABLE).stream()
                .filter(m -> m.getPurchaseDate() != null && m.getPurchaseDate().isBefore(cutoffDate))
                .forEach(m -> items.add(AgingInventoryItem.builder()
                        .vehicleType("MOTORCYCLE")
                        .vehicleId(m.getId())
                        .vinNumber(m.getVinNumber())
                        .make(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getMake() : null)
                        .model(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getModel() : null)
                        .year(m.getManufactureYear())
                        .daysInInventory(calculateDaysInInventory(m.getPurchaseDate()))
                        .purchasePrice(m.getPurchasePrice())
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
                .description(String.format("%s %s sold for $%,.2f",
                        sale.getMotorcycle() != null ? "Motorcycle" : "Car",
                        sale.getMotorcycle() != null ? sale.getMotorcycle().getVinNumber() : sale.getCar().getVinNumber(),
                        sale.getSalePrice()))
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
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        
        return sales().stream()
                .filter(s -> !s.getSaleDate().toLocalDate().isBefore(startOfMonth))
                .collect(Collectors.groupingBy(Sale::getEmployee))
                .entrySet().stream()
                .map(entry -> {
                    Employee employee = entry.getKey();
                    List<Sale> sales = entry.getValue();
                    
                    BigDecimal totalRevenue = sales.stream()
                            .map(Sale::getSalePrice)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    
                    BigDecimal totalCommission = sales.stream()
                            .map(Sale::getTotalCommission)
                            .filter(Objects::nonNull)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    
                    return EmployeePerformance.builder()
                            .employeeId(employee.getId())
                            .employeeName(employee.getName())
                            .position(employee.getPosition())
                            .salesCount((long) sales.size())
                            .totalCommission(totalCommission)
                            .totalRevenue(totalRevenue)
                            .build();
                })
                .sorted((e1, e2) -> e2.getSalesCount().compareTo(e1.getSalesCount()))
                .limit(5)
                .collect(Collectors.toList());
    }
    
    private SystemAlerts buildSystemAlerts() {
        LocalDateTime threeDaysFromNow = LocalDateTime.now().plusDays(3);
        long expiringReservations = reservationsExpiringBefore(
                ReservationStatus.CONFIRMED, threeDaysFromNow).size();
        
        // Not available: there is no definition of "inspection due" yet (see GET /car-inspections/requiring-inspection)
        Long inspectionsDue = null;
        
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
                    .severity("WARNING")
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
        Set<Long> myClientIds = inquiryRepository.findByAssignedEmployeeId(employeeId).stream()
                .map(Inquiry::getClient)
                .filter(Objects::nonNull)
                .map(Client::getId)
                .collect(Collectors.toSet());
        long activeReservations = reservations().stream()
                .filter(r -> r.getStatus() != null && r.getStatus().isActive())
                .filter(r -> r.getClient() != null && myClientIds.contains(r.getClient().getId()))
                .count();
        
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        List<Sale> monthlySales = ownSalesAfter(
                employeeId, startOfMonth.atStartOfDay());
        
        BigDecimal commissionEarned = monthlySales.stream()
                .map(Sale::getTotalCommission)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
        double conversionRate = (convertedInquiries + activeInquiries) > 0 ?
                (convertedInquiries * 100.0) / (convertedInquiries + activeInquiries) : 0.0;
        
        return SalesDashboardResponse.PersonalStats.builder()
                .activeInquiries(activeInquiries)
                .convertedInquiries(convertedInquiries)
                .activeReservations(activeReservations)
                .salesThisMonth((long) monthlySales.size())
                .commissionEarned(commissionEarned)
                .conversionRate(Math.round(conversionRate * 100.0) / 100.0)
                .build();
    }
    
    private SalesPipeline buildSalesPipeline(Long employeeId) {
        List<Inquiry> inquiries = visibleInquiries(inquiryRepository.findByAssignedEmployeeId(employeeId));

        Map<String, Long> inquiriesByStatus = inquiries.stream()
                .collect(Collectors.groupingBy(
                        i -> i.getStatus().name(),
                        Collectors.counting()
                ));

        // Not available: inquiries have no follow-up date yet
        return SalesPipeline.builder()
                .inquiriesByStatus(inquiriesByStatus)
                .followUpToday(null)
                .followUpThisWeek(null)
                .build();
    }
    
    private PerformanceMetrics buildSalesPerformance(Long employeeId) {
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        List<Sale> monthlySales = ownSalesAfter(
                employeeId, startOfMonth.atStartOfDay());
        
        BigDecimal avgSaleValue = monthlySales.isEmpty() ? BigDecimal.ZERO :
                monthlySales.stream()
                        .map(Sale::getSalePrice)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(monthlySales.size()), 2, RoundingMode.HALF_UP);
        
        return PerformanceMetrics.builder()
                .monthlySales((long) monthlySales.size())
                // Configured with dashboard.sales.monthly-target; null when no target is set
                .monthlyTarget(salesMonthlyTarget)
                .targetProgress(salesMonthlyTarget == null || salesMonthlyTarget <= 0 ? null
                        : Math.round(monthlySales.size() * 10000.0 / salesMonthlyTarget) / 100.0)
                .salesTrend(buildMonthlySalesTrend(employeeId))
                .avgSaleValue(avgSaleValue)
                .build();
    }
    
    private List<MonthlySalesData> buildMonthlySalesTrend(Long employeeId) {
        LocalDate now = LocalDate.now();
        List<Sale> ytdSales = sales().stream()
                .filter(s -> s.getEmployee().getId().equals(employeeId))
                .filter(s -> s.getSaleDate().toLocalDate().getYear() == now.getYear())
                .collect(Collectors.toList());
        
        Map<Integer, List<Sale>> salesByMonth = ytdSales.stream()
                .collect(Collectors.groupingBy(s -> s.getSaleDate().toLocalDate().getMonthValue()));
        
        List<MonthlySalesData> trend = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            List<Sale> monthSales = salesByMonth.getOrDefault(month, Collections.emptyList());
            BigDecimal revenue = monthSales.stream()
                    .map(Sale::getSalePrice)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            
            trend.add(MonthlySalesData.builder()
                    .month(month)
                    .monthName(java.time.Month.of(month).getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                    .salesCount((long) monthSales.size())
                    .revenue(revenue)
                    .build());
        }
        
        return trend;
    }
    
    private QuickActions buildQuickActions(Long employeeId) {
        long pendingResponses = inquiryRepository.countByAssignedEmployeeIdAndStatus(
                employeeId, InquiryStatus.OPEN);
        
        long followUpsDue = inquiryRepository.countByAssignedEmployeeIdAndStatus(
                employeeId, InquiryStatus.IN_PROGRESS);
        
        LocalDateTime threeDaysFromNow = LocalDateTime.now().plusDays(3);
        long expiringReservations = reservationRepository
                .findByStatusAndExpiryDateBefore(ReservationStatus.CONFIRMED, threeDaysFromNow)
                .size();
        
        return QuickActions.builder()
                .pendingResponses(pendingResponses)
                .followUpsDue(followUpsDue)
                .expiringReservations(expiringReservations)
                .items(new ArrayList<>())
                .build();
    }
    
    private InventorySummary buildInventorySummary() {
        List<Car> availableCars = carsByStatus(CarStatus.AVAILABLE);
        List<Motorcycle> availableMotorcycles = motorcyclesByStatus(MotorcycleStatus.AVAILABLE);

        LocalDate thirtyDaysAgo = LocalDate.now().minusDays(30);
        long newArrivals = availableCars.stream()
                .filter(car -> car.getPurchaseDate() != null && !car.getPurchaseDate().isBefore(thirtyDaysAgo))
                .count()
                + availableMotorcycles.stream()
                .filter(m -> m.getPurchaseDate() != null && !m.getPurchaseDate().isBefore(thirtyDaysAgo))
                .count();

        List<FeaturedCar> featured = new ArrayList<>();
        availableCars.stream().limit(5).forEach(car -> featured.add(FeaturedCar.builder()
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
        availableMotorcycles.stream().limit(Math.max(0, 5 - featured.size())).forEach(m -> featured.add(FeaturedCar.builder()
                .vehicleType("MOTORCYCLE")
                .vehicleId(m.getId())
                .vinNumber(m.getVinNumber())
                .make(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getMake() : null)
                .model(m.getMotorcycleModel() != null ? m.getMotorcycleModel().getModel() : null)
                .year(m.getManufactureYear())
                .sellingPrice(m.getSellingPrice())
                .status(m.getStatus().name())
                .build()));

        Map<String, Long> byType = new LinkedHashMap<>();
        byType.put("CAR", (long) availableCars.size());
        byType.put("MOTORCYCLE", (long) availableMotorcycles.size());

        return InventorySummary.builder()
                .totalAvailable((long) availableCars.size() + availableMotorcycles.size())
                .byType(byType)
                .newArrivals(newArrivals)
                .featured(featured)
                .build();
    }
    
    // ===== INSPECTOR DASHBOARD BUILDERS =====
    
    /** Not available: inspections are not scheduled in the system yet (no due or scheduled dates). */
    private InspectionQueue buildInspectionQueue() {
        return InspectionQueue.builder()
                .pendingInspections(null)
                .scheduledToday(null)
                .scheduledThisWeek(null)
                .overdue(null)
                .build();
    }
    
    /**
     * Not available: car inspections do not record who performed them, so there are no per-inspector figures.
     * (Organisation-wide inspection figures are in {@code vehicleStatus} and {@code recentInspections}.)
     */
    /**
     * The employee's own inspections (cars via inspector_id since V38, motorcycles via inspector_id). Inspection
     * duration is not recorded, so avgInspectionTime stays null.
     */
    private InspectorDashboardResponse.PersonalStats buildInspectorPersonalStats(Long employeeId) {
        if (employeeId == null) {
            return InspectorDashboardResponse.PersonalStats.builder().build();
        }
        List<CarInspection> cars = inspections().stream()
                .filter(i -> i.getInspector() != null && employeeId.equals(i.getInspector().getId()))
                .toList();
        List<com.wheelshiftpro.entity.MotorcycleInspection> motorcycles = motorcycleInspections().stream()
                .filter(i -> i.getInspector() != null && employeeId.equals(i.getInspector().getId()))
                .toList();

        long total = cars.size() + motorcycles.size();
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        long thisMonth = cars.stream().filter(i -> !i.getInspectionDate().isBefore(startOfMonth)).count()
                + motorcycles.stream().filter(i -> !i.getInspectionDate().isBefore(startOfMonth)).count();
        long withResult = cars.stream().filter(i -> i.getInspectionPass() != null).count() + motorcycles.size();
        long passed = cars.stream().filter(i -> Boolean.TRUE.equals(i.getInspectionPass())).count()
                + motorcycles.stream().filter(i -> Boolean.TRUE.equals(i.getPassed())).count();
        List<BigDecimal> costs = java.util.stream.Stream.concat(
                        cars.stream().map(CarInspection::getEstimatedRepairCost),
                        motorcycles.stream().map(com.wheelshiftpro.entity.MotorcycleInspection::getEstimatedRepairCost))
                .filter(Objects::nonNull)
                .toList();

        return InspectorDashboardResponse.PersonalStats.builder()
                .completedThisMonth(thisMonth)
                .totalCompleted(total)
                .passRate(withResult == 0 ? null : Math.round(passed * 10000.0 / withResult) / 100.0)
                .avgInspectionTime(null)
                .avgRepairCost(costs.isEmpty() ? null : costs.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(costs.size()), 2, java.math.RoundingMode.HALF_UP))
                .build();
    }
    
    private InspectorDashboardResponse.VehicleStatus buildVehicleStatus() {
        // Cars not inspected in the last year (same rule as GET /car-inspections/requiring-inspection)
        Specification<Car> requiring = CarInspectionServiceImpl.requiringInspection(LocalDate.now().minusDays(365));
        long needingInspection = scope().filter(ScopeContext::restrictsLocation)
                .map(s -> carRepository.count(requiring.and(ScopeSpecifications.<Car>vehicles(s))))
                .orElseGet(() -> carRepository.count(requiring));
        long failedInspections = inspections().stream()
                .filter(i -> i.getInspectionPass() != null && !i.getInspectionPass())
                .count()
                + motorcycleInspections().stream().filter(i -> Boolean.FALSE.equals(i.getPassed())).count();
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
        return locations().stream()
                .map(location -> InspectorDashboardResponse.LocationSummary.builder()
                        .locationId(location.getId())
                        .locationName(location.getName())
                        .vehicleCount((long) location.getCurrentVehicleCount())
                        .pendingInspections(null) // not available: inspections are not scheduled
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
        List<FinancialTransaction> allTransactions = transactions();
        
        BigDecimal totalRevenue = allTransactions.stream()
                .filter(t -> t.getTransactionType() == TransactionType.SALE)
                .map(FinancialTransaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
        BigDecimal totalExpenses = allTransactions.stream()
                .filter(t -> t.getTransactionType() == TransactionType.PURCHASE ||
                            t.getTransactionType() == TransactionType.REPAIR)
                .map(FinancialTransaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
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
    
    private TransactionSummary buildTransactionSummary() {
        // Not available: ledger rows have no status, so nothing is "pending"
        Long pendingCount = null;
        BigDecimal pendingAmount = null;
        
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        long completedThisMonth = transactions().stream()
                .filter(t -> !t.getTransactionDate().toLocalDate().isBefore(startOfMonth))
                .count();
        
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
        List<Sale> allSales = sales();
        
        BigDecimal totalProfit = BigDecimal.ZERO;
        int count = 0;
        double marginSum = 0;
        int marginCount = 0;
        Map<String, BigDecimal> profitByBodyType = new HashMap<>();
        
        List<VehicleProfitability> vehicleProfitability = new ArrayList<>();
        
        for (Sale sale : allSales) {
            Car car = sale.getCar();
            Motorcycle motorcycle = sale.getMotorcycle();
            BigDecimal vehiclePurchasePrice = car != null ? car.getPurchasePrice()
                    : motorcycle != null ? motorcycle.getPurchasePrice() : null;
            BigDecimal purchasePrice = vehiclePurchasePrice != null ?
                    vehiclePurchasePrice : BigDecimal.ZERO;
            BigDecimal sellingPrice = sale.getSalePrice();
            BigDecimal profit = sellingPrice.subtract(purchasePrice);
            
            double margin = purchasePrice.compareTo(BigDecimal.ZERO) == 0 ? 0.0 :
                    profit.divide(sellingPrice, 4, RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100))
                            .doubleValue();
            
            totalProfit = totalProfit.add(profit);
            count++;
            if (vehiclePurchasePrice != null && sellingPrice.compareTo(BigDecimal.ZERO) > 0) {
                marginSum += margin;
                marginCount++;
            }
            if (car != null && car.getCarModel() != null && car.getCarModel().getBodyType() != null) {
                profitByBodyType.merge(car.getCarModel().getBodyType(), profit, BigDecimal::add);
            }
            
            if (vehicleProfitability.size() < 10) {
                vehicleProfitability.add(VehicleProfitability.builder()
                        .carId(car != null ? car.getId() : motorcycle != null ? motorcycle.getId() : null)
                        .vehicleType(car != null ? "CAR" : "MOTORCYCLE")
                        .vinNumber(car != null ? car.getVinNumber() : motorcycle != null ? motorcycle.getVinNumber() : null)
                        .make(car != null ? car.getCarModel().getMake()
                                : motorcycle != null ? motorcycle.getMotorcycleModel().getMake() : null)
                        .model(car != null ? car.getCarModel().getModel()
                                : motorcycle != null ? motorcycle.getMotorcycleModel().getModel() : null)
                        .purchasePrice(purchasePrice)
                        .sellingPrice(sellingPrice)
                        .profit(profit)
                        .margin(Math.round(margin * 100.0) / 100.0)
                        .build());
            }
        }
        
        BigDecimal avgProfitPerVehicle = count == 0 ? BigDecimal.ZERO :
                totalProfit.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        
        return Profitability.builder()
                .avgProfitPerVehicle(avgProfitPerVehicle)
                // Average margin over sales whose purchase price is known; null without such sales
                .avgMargin(marginCount == 0 ? null : Math.round(marginSum / marginCount * 100.0) / 100.0)
                // Car body type with the highest total profit; null without car sales
                .bestPerformingCategory(profitByBodyType.entrySet().stream()
                        .max(Map.Entry.comparingByValue())
                        .map(Map.Entry::getKey)
                        .orElse(null))
                .vehicleProfitability(vehicleProfitability)
                .build();
    }
    
    /** Not available: payments have no due dates and deposits are not tracked as receivables. */
    private AgingAnalysis buildAgingAnalysis() {
        return AgingAnalysis.builder()
                .overduePayments(null)
                .overdueAmount(null)
                .pendingDeposits(null)
                .build();
    }
    
    /** Spending is real; budget, remaining and utilisation need dashboard.finance.total-budget (else null). */
    private BudgetTracking buildBudgetTracking() {
        BigDecimal totalBudget = financeTotalBudget;

        BigDecimal spent = transactions().stream()
                .filter(t -> t.getTransactionType() == TransactionType.PURCHASE ||
                            t.getTransactionType() == TransactionType.REPAIR)
                .map(FinancialTransaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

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

        List<CarMovement> carMovements = visible(
                carMovementRepository.findByMovedAtBetween(since, now, Pageable.unpaged()).getContent(),
                (s, m) -> s.allowsVehicle(m.getCar(), null));
        List<MotorcycleMovement> motorcycleMovements = visible(
                motorcycleMovementRepository.findByMovedAtBetween(since, now),
                (s, m) -> s.allowsVehicle(null, m.getMotorcycle()));

        List<RecentMovement> all = new ArrayList<>();
        carMovements.forEach(m -> all.add(recentMovement(m.getId(), "CAR", m.getCar() != null ? m.getCar().getId() : null,
                m.getCar() != null ? m.getCar().getVinNumber() : null, m.getFromLocation(), m.getToLocation(),
                m.getMovedAt(), m.getMovedBy())));
        motorcycleMovements.forEach(m -> all.add(recentMovement(m.getId(), "MOTORCYCLE",
                m.getMotorcycle() != null ? m.getMotorcycle().getId() : null,
                m.getMotorcycle() != null ? m.getMotorcycle().getVinNumber() : null, m.getFromLocation(),
                m.getToLocation(), m.getMovedAt(), m.getMovedBy())));

        java.util.function.Predicate<LocalDateTime> fromToday = t -> t != null && !t.isBefore(startOfToday);
        java.util.function.Predicate<LocalDateTime> fromThisWeek = t -> t != null && !t.isBefore(startOfWeek);
        long today = carMovements.stream().filter(m -> fromToday.test(m.getMovedAt())).count()
                + motorcycleMovements.stream().filter(m -> fromToday.test(m.getMovedAt())).count();
        long thisWeek = carMovements.stream().filter(m -> fromThisWeek.test(m.getMovedAt())).count()
                + motorcycleMovements.stream().filter(m -> fromThisWeek.test(m.getMovedAt())).count();

        return MovementActivity.builder()
                .todayMovements(today)
                .thisWeekMovements(thisWeek)
                .pendingTransfers(null) // not available: moves are immediate, there are no pending transfers
                .recentMovements(all.stream()
                        .sorted(Comparator.comparing(RecentMovement::getMovedAt).reversed())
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

        // Vehicles (cars and motorcycles) in maintenance per storage location ("Unassigned" without one)
        Map<String, Long> byLocation = java.util.stream.Stream.concat(
                        carsByStatus(CarStatus.MAINTENANCE).stream().map(Car::getStorageLocation),
                        motorcyclesByStatus(MotorcycleStatus.MAINTENANCE).stream().map(Motorcycle::getStorageLocation))
                .collect(Collectors.groupingBy(
                        location -> location != null ? location.getName() : "Unassigned",
                        Collectors.counting()));

        return MaintenanceStatus.builder()
                .vehiclesInMaintenance(vehiclesInMaintenance)
                .byLocation(byLocation)
                .avgMaintenanceTime(null) // not available: maintenance start/end is not recorded
                .build();
    }
    
    /** Not available: turnover needs sale-to-arrival history per category, which is not computed yet. */
    private LocationPerformance buildLocationPerformance() {
        return LocationPerformance.builder()
                .avgTurnoverDays(null)
                .fastestMovingCategory(null)
                .slowestMovingCategory(null)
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
                            .severity("INFO")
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
        return sales().stream()
                .filter(s -> !s.getSaleDate().toLocalDate().isBefore(startOfMonth))
                .count();
    }
    
    /** Average days in inventory of AVAILABLE cars and motorcycles with a purchase date. */
    private Double calculateAverageInventoryAge() {
        double avg = java.util.stream.Stream.concat(
                        carsByStatus(CarStatus.AVAILABLE).stream().map(Car::getPurchaseDate),
                        motorcyclesByStatus(MotorcycleStatus.AVAILABLE).stream().map(Motorcycle::getPurchaseDate))
                .filter(Objects::nonNull)
                .mapToInt(this::calculateDaysInInventory)
                .average()
                .orElse(0.0);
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

    private <T> List<T> visible(List<T> rows, java.util.function.BiPredicate<ScopeContext, T> allowed) {
        return scope().map(s -> rows.stream().filter(r -> allowed.test(s, r)).toList()).orElse(rows);
    }

    private List<Sale> sales() {
        return visible(saleRepository.findAll(),
                (s, sale) -> s.allowsVehicle(sale.getCar(), sale.getMotorcycle()) && s.allowsOwner(sale.getEmployee()));
    }

    private List<Sale> recentSales(Pageable pageable) {
        return scope().map(s -> saleRepository.findAll(SaleServiceImpl.scopeSpec(s), pageable).getContent())
                .orElseGet(() -> saleRepository.findAll(pageable).getContent());
    }

    /** The employee's own sales; a location scope still applies. */
    private List<Sale> ownSalesAfter(Long employeeId, LocalDateTime after) {
        return visible(saleRepository.findByEmployeeIdAndSaleDateAfter(employeeId, after),
                (s, sale) -> s.allowsVehicle(sale.getCar(), sale.getMotorcycle()));
    }

    private List<FinancialTransaction> transactions() {
        return visible(financialTransactionRepository.findAll(),
                (s, tx) -> s.allowsVehicle(tx.getCar(), tx.getMotorcycle()));
    }

    private List<CarInspection> inspections() {
        return visible(carInspectionRepository.findAll(), (s, inspection) -> s.allowsVehicle(inspection.getCar(), null));
    }

    private List<CarInspection> recentInspections(Pageable pageable) {
        return scope().map(s -> carInspectionRepository.findAll(CarInspectionServiceImpl.scopeSpec(s), pageable).getContent())
                .orElseGet(() -> carInspectionRepository.findAll(pageable).getContent());
    }

    private List<StorageLocation> locations() {
        return visible(storageLocationRepository.findAll(), (s, location) -> s.allowsLocation(location.getId()));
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

    private List<Motorcycle> motorcyclesByStatus(MotorcycleStatus status) {
        return visible(motorcycleRepository.findByStatus(status), (s, m) -> s.allowsVehicle(null, m));
    }

    private List<com.wheelshiftpro.entity.MotorcycleInspection> motorcycleInspections() {
        return visible(motorcycleInspectionRepository.findAll(),
                (s, inspection) -> s.allowsVehicle(null, inspection.getMotorcycle()));
    }

    private List<Car> carsByStatus(CarStatus status) {
        return visible(carRepository.findByStatus(status), (s, car) -> s.allowsVehicle(car, null));
    }

    private List<Car> agingCars(CarStatus status, LocalDate purchasedBefore, Pageable pageable) {
        return scope().filter(ScopeContext::restrictsLocation)
                .map(s -> carRepository.findAll(ScopeSpecifications.<Car>vehicles(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))
                        .and((r, q, cb) -> cb.lessThan(r.get("purchaseDate"), purchasedBefore)), pageable).getContent())
                .orElseGet(() -> carRepository.findByStatusAndPurchaseDateBefore(status, purchasedBefore, pageable));
    }

    private long inquiryCount(InquiryStatus status) {
        return scope().map(s -> inquiryRepository.count(InquiryServiceImpl.scopeSpec(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))))
                .orElseGet(() -> inquiryRepository.countByStatus(status));
    }

    private List<Inquiry> visibleInquiries(List<Inquiry> inquiries) {
        return visible(inquiries, (s, inquiry) -> s.allowsVehicle(inquiry.getCar(), inquiry.getMotorcycle()));
    }

    private long reservationCount(ReservationStatus status) {
        return scope().map(s -> reservationRepository.count(ReservationServiceImpl.scopeSpec(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))))
                .orElseGet(() -> reservationRepository.countByStatus(status));
    }

    private List<Reservation> reservations() {
        return scope().map(s -> reservationRepository.findAll(ReservationServiceImpl.scopeSpec(s)))
                .orElseGet(reservationRepository::findAll);
    }

    private List<Reservation> reservationsExpiringBefore(ReservationStatus status, LocalDateTime before) {
        return scope().map(s -> reservationRepository.findAll(ReservationServiceImpl.scopeSpec(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))
                        .and((r, q, cb) -> cb.lessThan(r.get("expiryDate"), before))))
                .orElseGet(() -> reservationRepository.findByStatusAndExpiryDateBefore(status, before));
    }

    /** @param status null counts every employee; the directory follows DEPARTMENT scope */
    private long employeeCount(EmployeeStatus status) {
        Optional<ScopeContext> scope = scope().filter(s -> s.departments() != null);
        if (scope.isEmpty()) {
            return status == null ? employeeRepository.count() : employeeRepository.countByStatus(status);
        }
        return employeeRepository.findAll().stream()
                .filter(e -> status == null || e.getStatus() == status)
                .filter(e -> scope.get().departments().allows(e.getDepartment()))
                .count();
    }
}
