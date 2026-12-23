package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.StorageLocationOccupancy;

import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import org.springframework.data.jpa.domain.Specification;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.SaleMapper;
import com.wheelshiftpro.repository.*;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.ClientService;
import com.wheelshiftpro.service.SaleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class SaleServiceImpl implements SaleService {

    private final SaleRepository saleRepository;
    private static final List<ReservationStatus> ACTIVE_RESERVATION_STATUSES =
            List.of(ReservationStatus.PENDING, ReservationStatus.CONFIRMED);
    private static final List<ReservationStatus> RESERVATIONS_UNDONE_BY_SALE_DELETE =
            List.of(ReservationStatus.FULFILLED, ReservationStatus.PENDING, ReservationStatus.CONFIRMED);

    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final ClientRepository clientRepository;
    private final EmployeeRepository employeeRepository;
    private final ReservationRepository reservationRepository;
    private final StorageLocationRepository storageLocationRepository;
    private final FinancialTransactionRepository financialTransactionRepository;
    private final SaleMapper saleMapper;
    private final ClientService clientService;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;
    private final com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;

    @Override
    public SaleResponse createSale(SaleRequest request) {
        log.debug("Creating sale for car ID: {} / motorcycle ID: {}", request.getCarId(), request.getMotorcycleId());

        // Validate sale price
        if (request.getSalePrice() == null || request.getSalePrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Sale price must be greater than 0", "INVALID_SALE_PRICE");
        }

        // Validate sale date
        if (request.getSaleDate() != null && request.getSaleDate().isAfter(LocalDateTime.now())) {
            throw new BusinessException("Sale date cannot be in the future", "INVALID_SALE_DATE");
        }

        // Exactly one vehicle (car XOR motorcycle)
        boolean forMotorcycle = request.getMotorcycleId() != null;
        if (forMotorcycle && request.getCarId() != null) {
            throw new BusinessException("Provide either carId or motorcycleId, not both", "SINGLE_VEHICLE_REQUIRED");
        }
        if (!forMotorcycle && request.getCarId() == null) {
            throw new BusinessException("A carId or motorcycleId is required", "VEHICLE_REQUIRED");
        }

        Car car = null;
        Motorcycle motorcycle = null;
        if (forMotorcycle) {
            motorcycle = motorcycleRepository.findById(request.getMotorcycleId())
                    .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", request.getMotorcycleId()));
            if (motorcycle.getStatus() == MotorcycleStatus.SOLD) {
                throw new BusinessException("Motorcycle is already sold", "MOTORCYCLE_ALREADY_SOLD");
            }
        } else {
            car = carRepository.findById(request.getCarId())
                    .orElseThrow(() -> new ResourceNotFoundException("Car", "id", request.getCarId()));
            if (car.getStatus() == CarStatus.SOLD) {
                throw new BusinessException("Car is already sold", "CAR_ALREADY_SOLD");
            }
        }

        Client client = clientRepository.findById(request.getClientId())
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", request.getClientId()));

        Employee employee = employeeRepository.findById(request.getEmployeeId())
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", request.getEmployeeId()));
        // BL 11.1: the sale is credited to a valid, active employee
        if (employee.getStatus() != EmployeeStatus.ACTIVE) {
            throw new BusinessException("Sales can only be recorded for an active employee", "EMPLOYEE_NOT_ACTIVE");
        }

        Sale sale = saleMapper.toEntity(request);
        sale.setClient(client);
        sale.setEmployee(employee);
        if (forMotorcycle) {
            sale.setMotorcycle(motorcycle);
            sale.setVehicleType(VehicleType.MOTORCYCLE);
        } else {
            sale.setCar(car);
            sale.setVehicleType(VehicleType.CAR);
        }

        // A scoped employee may only record sales they will be able to see
        assertSaleInScope(sale);

        // Calculate commission
        sale.calculateCommission();

        String vehicleLabel;
        String vin;
        if (forMotorcycle) {
            // Vehicle -> SOLD: it leaves stock and frees its slot at the storage location
            motorcycle.setStatus(MotorcycleStatus.SOLD);
            motorcycleRepository.save(motorcycle);
            StorageLocationOccupancy.release(storageLocationRepository, motorcycle.getStorageLocation(),
                    VehicleType.MOTORCYCLE);

            // Fulfil any active reservation of this motorcycle
            reservationRepository.findByMotorcycleIdAndStatusIn(motorcycle.getId(), ACTIVE_RESERVATION_STATUSES)
                    .forEach(reservation -> {
                        reservation.setStatus(ReservationStatus.FULFILLED);
                        reservationRepository.save(reservation);
                    });
            vehicleLabel = "Motorcycle ID: " + motorcycle.getId();
            vin = motorcycle.getVinNumber();
        } else {
            // Update car status
            car.setStatus(CarStatus.SOLD);
            carRepository.save(car);

            // The car leaves stock and frees its slot at the storage location
            StorageLocationOccupancy.release(storageLocationRepository, car.getStorageLocation(), VehicleType.CAR);

            // If there's an active reservation, mark it as fulfilled by this sale
            reservationRepository.findByCarIdAndStatusIn(car.getId(), ACTIVE_RESERVATION_STATUSES)
                    .forEach(reservation -> {
                        reservation.setStatus(ReservationStatus.FULFILLED);
                        reservationRepository.save(reservation);
                    });
            vehicleLabel = "Car ID: " + car.getId();
            vin = car.getVinNumber();
        }

        LocalDateTime saleDate = request.getSaleDate() != null ? request.getSaleDate() : LocalDateTime.now();
        if (sale.getSaleDate() == null) {
            sale.setSaleDate(saleDate);
        }

        // Increment client purchase count (lastPurchase follows the sale date, not today)
        clientService.incrementPurchaseCount(request.getClientId(), saleDate.toLocalDate());

        Sale saved = saleRepository.save(sale);

        // Create the sale's ledger row, linked to the sale so edits and deletes keep it in sync
        FinancialTransaction transaction = FinancialTransaction.builder()
                .sale(saved)
                .car(car)
                .motorcycle(motorcycle)
                .vehicleType(forMotorcycle ? VehicleType.MOTORCYCLE : VehicleType.CAR)
                .transactionType(TransactionType.SALE)
                .paymentMethod(saved.getPaymentMethod())
                .amount(request.getSalePrice())
                .transactionDate(saleDate)
                .description("Sale transaction for " + (forMotorcycle ? "motorcycle" : "car") + " VIN: " + vin)
                .build();
        financialTransactionRepository.save(transaction);

        auditService.log(AuditCategory.SALE, saved.getId(), "CREATE", AuditLevel.CRITICAL,
                resolveCurrentEmployee(),
                vehicleLabel + ", Price: " + request.getSalePrice() + ", Commission: " + saved.getTotalCommission());

        // BL 11.1: SALE_COMPLETED to finance and to the selling employee (commission), after commit
        java.util.List<Long> recipients = new java.util.ArrayList<>(
                com.wheelshiftpro.service.notifications.ActiveRecipients.idsWithRoles(employeeRepository,
                        com.wheelshiftpro.enums.rbac.RoleType.FINANCE));
        recipients.add(employee.getId());
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("saleId", saved.getId());
        data.put("carModel", vehicleLabel);
        data.put("clientName", client.getName());
        data.put("amount", request.getSalePrice());
        data.put("commission", saved.getTotalCommission());
        notificationEventHelper.notifyAfterCommit(recipients,
                com.wheelshiftpro.enums.notifications.NotificationEventType.SALE_COMPLETED, "Sale", saved.getId(), data);

        log.info("Created sale with ID: {}", saved.getId());
        return saleMapper.toResponse(saved);
    }

    @Override
    public SaleResponse updateSale(Long id, SaleRequest request) {
        log.debug("Updating sale ID: {}", id);

        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Sale", "id", id));
        assertSaleInScope(sale);

        // Prevent changing the car/motorcycle after sale is created
        if (request.getCarId() != null
                && (sale.getCar() == null || !request.getCarId().equals(sale.getCar().getId()))) {
            throw new BusinessException("Cannot change car after sale is recorded", "IMMUTABLE_VEHICLE");
        }
        if (request.getMotorcycleId() != null
                && (sale.getMotorcycle() == null || !request.getMotorcycleId().equals(sale.getMotorcycle().getId()))) {
            throw new BusinessException("Cannot change motorcycle after sale is recorded", "IMMUTABLE_VEHICLE");
        }

        // Same rules as createSale
        if (request.getSalePrice() != null && request.getSalePrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Sale price must be greater than 0", "INVALID_SALE_PRICE");
        }
        if (request.getSaleDate() != null && request.getSaleDate().isAfter(LocalDateTime.now())) {
            throw new BusinessException("Sale date cannot be in the future", "INVALID_SALE_DATE");
        }

        BigDecimal previousPrice = sale.getSalePrice();
        BigDecimal previousRate = sale.getCommissionRate();
        LocalDateTime previousDate = sale.getSaleDate();
        saleMapper.updateEntityFromRequest(request, sale);

        // BL 11.2: price or rate may have changed; recalculating is cheap and always correct
        sale.calculateCommission();

        Sale updated = saleRepository.save(sale);

        // Keep the sale's SALE ledger row in step with the sale
        syncLedgerRows(updated);

        // lastPurchase follows the client's latest sale date
        if (!java.util.Objects.equals(previousDate, updated.getSaleDate())) {
            refreshLastPurchase(updated.getClient(), null);
        }

        auditService.log(AuditCategory.SALE, id, "UPDATE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "Price: " + previousPrice + " → " + updated.getSalePrice()
                        + ", Commission rate: " + previousRate + " → " + updated.getCommissionRate()
                        + ", Commission: " + updated.getTotalCommission());

        log.info("Updated sale ID: {}", id);
        return saleMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public SaleResponse getSaleById(Long id) {
        log.debug("Fetching sale ID: {}", id);

        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Sale", "id", id));
        assertSaleInScope(sale);

        return saleMapper.toResponse(sale);
    }

    @Override
    @Transactional(readOnly = true)
    public SaleResponse getSaleByCarId(Long carId) {
        log.debug("Fetching sale for car ID: {}", carId);

        Sale sale = saleRepository.findByCarId(carId)
                .orElseThrow(() -> new ResourceNotFoundException("Sale", "carId", carId));
        assertSaleInScope(sale);

        return saleMapper.toResponse(sale);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<SaleResponse> getAllSales(int page, int size) {
        log.debug("Fetching all sales - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("saleDate").descending());
        Page<Sale> salesPage = page(ScopeSpecifications.all(), pageable, () -> saleRepository.findAll(pageable));

        return buildPageResponse(salesPage);
    }

    @Override
    public void deleteSale(Long id) {
        log.debug("Deleting sale ID: {}", id);

        Sale sale = saleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Sale", "id", id));

        boolean motorcycleSale = sale.getMotorcycle() != null;

        // Block if money was recorded against the vehicle after the sale (refunds, fees, ...). The sale's
        // own SALE ledger row (linked by sale_id) is removed with it; earlier history (purchase, repairs,
        // deposit) stays.
        LocalDateTime since = sale.getSaleDate() != null ? sale.getSaleDate() : LocalDateTime.MIN;
        if (motorcycleSale) {
            if (financialTransactionRepository.existsPostSaleActivityForMotorcycle(sale.getMotorcycle().getId(), since)) {
                throw new BusinessException(
                        "Cannot delete sale: financial transactions were recorded for this motorcycle after the sale",
                        "HAS_FINANCIAL_TRANSACTIONS");
            }
        } else if (financialTransactionRepository.existsPostSaleActivityForCar(sale.getCar().getId(), since)) {
            throw new BusinessException(
                    "Cannot delete sale: financial transactions were recorded for this car after the sale",
                    "HAS_FINANCIAL_TRANSACTIONS");
        }
        List<FinancialTransaction> ownSaleRows = ledgerRowsOf(sale);
        if (!ownSaleRows.isEmpty()) {
            financialTransactionRepository.deleteAll(ownSaleRows);
        }

        // Revert vehicle status. The reservations the sale fulfilled (FULFILLED; a vehicle has at most one
        // sale, so these are this sale's) are cancelled, and so is anything still active, so the vehicle
        // can be reserved again.
        List<Reservation> consumed;
        if (motorcycleSale) {
            Motorcycle motorcycle = sale.getMotorcycle();
            // Back in stock: takes its slot again (409 LOCATION_FULL if the location filled up meanwhile)
            StorageLocationOccupancy.occupy(storageLocationRepository, motorcycle.getStorageLocation(),
                    VehicleType.MOTORCYCLE);
            motorcycle.setStatus(MotorcycleStatus.AVAILABLE);
            motorcycleRepository.save(motorcycle);
            consumed = reservationRepository.findByMotorcycleIdAndStatusIn(motorcycle.getId(), RESERVATIONS_UNDONE_BY_SALE_DELETE);
        } else {
            Car car = sale.getCar();
            StorageLocationOccupancy.occupy(storageLocationRepository, car.getStorageLocation(), VehicleType.CAR);
            car.setStatus(CarStatus.AVAILABLE);
            // Car.sale cascades: while the car still points at the sale, the flush would undo the delete below
            car.setSale(null);
            carRepository.save(car);
            consumed = reservationRepository.findByCarIdAndStatusIn(car.getId(), RESERVATIONS_UNDONE_BY_SALE_DELETE);
        }
        consumed.forEach(reservation -> {
            reservation.setStatus(ReservationStatus.CANCELLED);
            reservationRepository.save(reservation);
        });

        // Decrement client purchase count; lastPurchase falls back to the client's latest remaining sale
        Client client = sale.getClient();
        boolean clientChanged = false;
        if (client.getTotalPurchases() > 0) {
            client.setTotalPurchases(client.getTotalPurchases() - 1);
            clientChanged = true;
        }
        clientChanged |= applyLastPurchase(client, saleRepository.findLatestSaleDateForClient(client.getId(), id));
        if (clientChanged) {
            clientRepository.save(client);
        }

        auditService.log(AuditCategory.SALE, id, "DELETE", AuditLevel.CRITICAL,
                resolveCurrentEmployee(), "Sale deleted, " + (motorcycleSale ? "motorcycle" : "car") + " reverted to AVAILABLE");

        saleRepository.delete(sale);
        log.info("Deleted sale ID: {}", id);
    }

    /**
     * The sale's ledger rows: linked by {@code sale_id}. Rows written before the link existed (and not back-filled)
     * are found as the vehicle's unlinked SALE rows.
     */
    private List<FinancialTransaction> ledgerRowsOf(Sale sale) {
        List<FinancialTransaction> linked = financialTransactionRepository.findBySaleId(sale.getId());
        if (!linked.isEmpty()) {
            return linked;
        }
        List<FinancialTransaction> vehicleRows = sale.getMotorcycle() != null
                ? financialTransactionRepository.findByMotorcycleIdAndTransactionType(sale.getMotorcycle().getId(), TransactionType.SALE)
                : financialTransactionRepository.findByCarIdAndTransactionType(sale.getCar().getId(), TransactionType.SALE);
        return vehicleRows.stream().filter(row -> row.getSale() == null).toList();
    }

    /** Copies the sale's price and date onto its SALE ledger row(s), linking legacy rows on the way. */
    private void syncLedgerRows(Sale sale) {
        for (FinancialTransaction row : ledgerRowsOf(sale)) {
            if (row.getTransactionType() != TransactionType.SALE) {
                continue;
            }
            row.setSale(sale);
            row.setAmount(sale.getSalePrice());
            row.setPaymentMethod(sale.getPaymentMethod());
            if (sale.getSaleDate() != null) {
                row.setTransactionDate(sale.getSaleDate());
            }
            financialTransactionRepository.save(row);
        }
    }

    /** Recomputes {@code lastPurchase} from the client's sales (ignoring sale {@code excludedSaleId}). */
    private void refreshLastPurchase(Client client, Long excludedSaleId) {
        if (client == null) {
            return;
        }
        LocalDateTime latest = saleRepository.findLatestSaleDateForClient(client.getId(),
                excludedSaleId != null ? excludedSaleId : -1L);
        if (applyLastPurchase(client, latest)) {
            clientRepository.save(client);
        }
    }

    private static boolean applyLastPurchase(Client client, LocalDateTime latestSaleDate) {
        java.time.LocalDate value = latestSaleDate != null ? latestSaleDate.toLocalDate() : null;
        if (java.util.Objects.equals(client.getLastPurchase(), value)) {
            return false;
        }
        client.setLastPurchase(value);
        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<SaleResponse> getSalesByClient(Long clientId, int page, int size) {
        log.debug("Fetching sales for client ID: {}", clientId);

        if (!clientRepository.existsById(clientId)) {
            throw new ResourceNotFoundException("Client", "id", clientId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("saleDate").descending());
        Page<Sale> salesPage = page((r, q, cb) -> cb.equal(r.get("client").get("id"), clientId), pageable,
                () -> saleRepository.findByClientId(clientId, pageable));

        return buildPageResponse(salesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<SaleResponse> getSalesByEmployee(Long employeeId, int page, int size) {
        log.debug("Fetching sales for employee ID: {}", employeeId);

        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException("Employee", "id", employeeId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("saleDate").descending());
        Page<Sale> salesPage = page((r, q, cb) -> cb.equal(r.get("employee").get("id"), employeeId), pageable,
                () -> saleRepository.findByEmployeeId(employeeId, pageable));

        return buildPageResponse(salesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<SaleResponse> getSalesByDateRange(LocalDateTime startDate, LocalDateTime endDate, int page, int size) {
        log.debug("Fetching sales between {} and {}", startDate, endDate);

        Pageable pageable = PageRequests.of(page, size, Sort.by("saleDate").descending());
        Page<Sale> salesPage = page(saleDateBetween(startDate, endDate), pageable,
                () -> saleRepository.findBySaleDateBetween(startDate, endDate, pageable));

        return buildPageResponse(salesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateTotalRevenue(LocalDateTime startDate, LocalDateTime endDate) {
        log.debug("Calculating total revenue between {} and {}", startDate, endDate);

        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        if (scope.isPresent()) {
            return sumScoped(scope.get(), startDate, endDate, Sale::getSalePrice);
        }
        BigDecimal total = saleRepository.calculateTotalRevenue(startDate, endDate);
        return total != null ? total : BigDecimal.ZERO;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateTotalCommission(LocalDateTime startDate, LocalDateTime endDate) {
        log.debug("Calculating total commission between {} and {}", startDate, endDate);

        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        if (scope.isPresent()) {
            return sumScoped(scope.get(), startDate, endDate, Sale::getTotalCommission);
        }
        BigDecimal total = saleRepository.calculateTotalCommission(startDate, endDate);
        return total != null ? total : BigDecimal.ZERO;
    }

    // ---- data scope ----

    /** Sales follow the vehicle's location and the selling employee (ASSIGNMENT / DEPARTMENT). */
    public static Specification<Sale> scopeSpec(ScopeContext scope) {
        return ScopeSpecifications.<Sale>vehicleLocation(scope, "car", "motorcycle")
                .and(ScopeSpecifications.owner(scope, "employee"));
    }

    private void assertSaleInScope(Sale sale) {
        dataScopeFilter.check(scope -> scope.allowsVehicle(sale.getCar(), sale.getMotorcycle())
                && scope.allowsOwner(sale.getEmployee()), ResourceType.SALE, sale.getId());
    }

    private Page<Sale> page(Specification<Sale> criteria, Pageable pageable, Supplier<Page<Sale>> unrestricted) {
        return dataScopeFilter.restriction()
                .map(scope -> saleRepository.findAll(criteria.and(scopeSpec(scope)), pageable))
                .orElseGet(unrestricted);
    }

    private static Specification<Sale> saleDateBetween(LocalDateTime startDate, LocalDateTime endDate) {
        return (r, q, cb) -> cb.between(r.get("saleDate"), startDate, endDate);
    }

    private BigDecimal sumScoped(ScopeContext scope, LocalDateTime startDate, LocalDateTime endDate,
                                 Function<Sale, BigDecimal> amount) {
        return saleRepository.findAll(saleDateBetween(startDate, endDate).and(scopeSpec(scope))).stream()
                .map(amount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }



    private PageResponse<SaleResponse> buildPageResponse(Page<Sale> page) {
        List<SaleResponse> content = saleMapper.toResponseList(page.getContent());

        return PageResponse.<SaleResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }
}
