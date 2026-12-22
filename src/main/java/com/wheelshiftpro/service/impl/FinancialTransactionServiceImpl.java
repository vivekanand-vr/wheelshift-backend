package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.entity.Motorcycle;
import java.util.LinkedHashMap;
import com.wheelshiftpro.dto.response.FinancialSummaryResponse;
import com.wheelshiftpro.dto.request.FinancialTransactionRequest;
import com.wheelshiftpro.dto.response.FinancialTransactionResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.PaymentMethod;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.FinancialTransactionMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.FinancialTransactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class FinancialTransactionServiceImpl implements FinancialTransactionService {

    private final FinancialTransactionRepository financialTransactionRepository;
    private final FinancialTransactionMapper financialTransactionMapper;
    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final EmployeeRepository employeeRepository;
    private final SaleRepository saleRepository;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;

    @Override
    public FinancialTransactionResponse createTransaction(FinancialTransactionRequest request) {
        log.debug("Creating financial transaction for car ID: {} / motorcycle ID: {}",
                request.getCarId(), request.getMotorcycleId());

        // Validate amount
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Amount must be greater than 0", "INVALID_AMOUNT");
        }

        // Validate transaction date
        if (request.getTransactionDate() != null && request.getTransactionDate().isAfter(LocalDateTime.now())) {
            throw new BusinessException("Transaction date cannot be in the future", "INVALID_TRANSACTION_DATE");
        }

        FinancialTransaction transaction = financialTransactionMapper.toEntity(request);
        applyVehicle(transaction, request);

        FinancialTransaction saved = financialTransactionRepository.save(transaction);

        auditService.log(AuditCategory.FINANCIAL_TRANSACTION, saved.getId(), "CREATE", AuditLevel.CRITICAL,
                resolveCurrentEmployee(), "Type: " + saved.getTransactionType() + ", Amount: " + saved.getAmount());

        log.info("Created transaction with ID: {}", saved.getId());
        return financialTransactionMapper.toResponse(saved);
    }

    @Override
    public FinancialTransactionResponse updateTransaction(Long id, FinancialTransactionRequest request) {
        log.debug("Updating transaction ID: {}", id);

        FinancialTransaction transaction = financialTransactionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("FinancialTransaction", "id", id));
        assertInScope(transaction);

        // Block auto-created SALE transactions from being freely edited
        if (transaction.getTransactionType() == TransactionType.SALE) {
            throw new BusinessException("Auto-created SALE transactions require SUPER_ADMIN authorization", "IMMUTABLE_TRANSACTION");
        }

        financialTransactionMapper.updateEntityFromRequest(request, transaction);
        applyVehicle(transaction, request);
        FinancialTransaction updated = financialTransactionRepository.save(transaction);

        auditService.log(AuditCategory.FINANCIAL_TRANSACTION, id, "UPDATE", AuditLevel.CRITICAL,
                resolveCurrentEmployee(), "Transaction updated");

        log.info("Updated transaction ID: {}", id);
        return financialTransactionMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public FinancialTransactionResponse getTransactionById(Long id) {
        log.debug("Fetching transaction ID: {}", id);

        FinancialTransaction transaction = financialTransactionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("FinancialTransaction", "id", id));
        assertInScope(transaction);

        return financialTransactionMapper.toResponse(transaction);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FinancialTransactionResponse> getAllTransactions(int page, int size) {
        log.debug("Fetching all transactions - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("transactionDate").descending());
        Page<FinancialTransaction> transactionsPage = financialTransactionRepository.findAll(
                scoped(ScopeSpecifications.all()), pageable);

        return buildPageResponse(transactionsPage);
    }

    @Override
    public void deleteTransaction(Long id) {
        log.debug("Deleting transaction ID: {}", id);

        if (!financialTransactionRepository.existsById(id)) {
            throw new ResourceNotFoundException("FinancialTransaction", "id", id);
        }
        dataScopeFilter.check(scope -> financialTransactionRepository.exists(
                ((Specification<FinancialTransaction>) (r, q, cb) -> cb.equal(r.get("id"), id)).and(scopeSpec(scope))),
                ResourceType.TRANSACTION, id);

        auditService.log(AuditCategory.FINANCIAL_TRANSACTION, id, "DELETE", AuditLevel.CRITICAL,
                resolveCurrentEmployee(), "Transaction deleted");

        financialTransactionRepository.deleteById(id);
        log.info("Deleted transaction ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FinancialTransactionResponse> searchTransactions(Long saleId, TransactionType transactionType,
                                                                          PaymentMethod paymentMethod, LocalDate startDate,
                                                                          LocalDate endDate, int page, int size) {
        log.debug("Searching transactions with filters - saleId: {}, type: {}, method: {}, startDate: {}, endDate: {}",
                saleId, transactionType, paymentMethod, startDate, endDate);

        Pageable pageable = PageRequests.of(page, size, Sort.by("transactionDate").descending());

        // Build specification for filtering
        Specification<FinancialTransaction> spec = (root, query, cb) -> cb.conjunction();

        if (saleId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("sale").get("id"), saleId));
        }

        if (transactionType != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("transactionType"), transactionType));
        }

        if (paymentMethod != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("paymentMethod"), paymentMethod));
        }

        if (startDate != null) {
            LocalDateTime startDateTime = startDate.atStartOfDay();
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("transactionDate"), startDateTime));
        }

        if (endDate != null) {
            LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();
            spec = spec.and((root, query, cb) -> cb.lessThan(root.get("transactionDate"), endDateTime));
        }

        Page<FinancialTransaction> transactionsPage = financialTransactionRepository.findAll(scoped(spec), pageable);

        return buildPageResponse(transactionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FinancialTransactionResponse> getTransactionsBySaleId(Long saleId, int page, int size) {
        log.debug("Fetching transactions for sale ID: {}", saleId);

        if (!saleRepository.existsById(saleId)) {
            throw new ResourceNotFoundException("Sale", "id", saleId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("transactionDate").descending());
        Specification<FinancialTransaction> spec = (root, query, cb) -> cb.equal(root.get("sale").get("id"), saleId);
        Page<FinancialTransaction> transactionsPage = financialTransactionRepository.findAll(scoped(spec), pageable);

        return buildPageResponse(transactionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FinancialTransactionResponse> getTransactionsByType(TransactionType transactionType, int page, int size) {
        log.debug("Fetching transactions by type: {}", transactionType);

        Pageable pageable = PageRequests.of(page, size, Sort.by("transactionDate").descending());
        Page<FinancialTransaction> transactionsPage = dataScopeFilter.restriction().isPresent()
                ? financialTransactionRepository.findAll(scoped(
                        (root, query, cb) -> cb.equal(root.get("transactionType"), transactionType)), pageable)
                : financialTransactionRepository.findByTransactionType(transactionType, pageable);

        return buildPageResponse(transactionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FinancialTransactionResponse> getTransactionsByPaymentMethod(PaymentMethod paymentMethod, int page, int size) {
        log.debug("Fetching transactions by payment method: {}", paymentMethod);

        Pageable pageable = PageRequests.of(page, size, Sort.by("transactionDate").descending());
        Specification<FinancialTransaction> spec = (root, query, cb) -> cb.equal(root.get("paymentMethod"), paymentMethod);
        Page<FinancialTransaction> transactionsPage = financialTransactionRepository.findAll(scoped(spec), pageable);

        return buildPageResponse(transactionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FinancialTransactionResponse> getTransactionsByDateRange(LocalDate startDate, LocalDate endDate,
                                                                                  int page, int size) {
        log.debug("Fetching transactions between {} and {}", startDate, endDate);

        Pageable pageable = PageRequests.of(page, size, Sort.by("transactionDate").descending());
        LocalDateTime startDateTime = startDate.atStartOfDay();
        LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

        Page<FinancialTransaction> transactionsPage = dataScopeFilter.restriction().isPresent()
                ? financialTransactionRepository.findAll(scoped(
                        (root, query, cb) -> cb.between(root.get("transactionDate"), startDateTime, endDateTime)), pageable)
                : financialTransactionRepository.findByTransactionDateBetween(startDateTime, endDateTime, pageable);

        return buildPageResponse(transactionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public Double calculateTotalByType(TransactionType transactionType, LocalDate startDate, LocalDate endDate) {
        log.debug("Calculating total for type: {} between {} and {}", transactionType, startDate, endDate);

        LocalDateTime startDateTime = startDate.atStartOfDay();
        LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

        Specification<FinancialTransaction> spec = (root, query, cb) -> cb.and(
                cb.equal(root.get("transactionType"), transactionType),
                cb.between(root.get("transactionDate"), startDateTime, endDateTime)
        );
        List<FinancialTransaction> transactions = financialTransactionRepository.findAll(scoped(spec));

        double total = transactions.stream()
                .map(FinancialTransaction::getAmount)
                .mapToDouble(BigDecimal::doubleValue)
                .sum();

        log.info("Total amount for type {}: {}", transactionType, total);
        return total;
    }

    @Override
    @Transactional(readOnly = true)
    public FinancialSummaryResponse getFinancialSummary(LocalDate startDate, LocalDate endDate) {
        log.debug("Fetching financial summary between {} and {}", startDate, endDate);

        LocalDateTime startInclusive = startDate.atStartOfDay();
        LocalDateTime endExclusive = endDate.plusDays(1).atStartOfDay();

        List<FinancialTransaction> transactions = financialTransactionRepository.findAll(scoped(
                (root, query, cb) -> cb.and(
                        cb.greaterThanOrEqualTo(root.get("transactionDate"), startInclusive),
                        cb.lessThan(root.get("transactionDate"), endExclusive)
                )
        ));

        // Every enum value is present (zero when no transactions) so clients get a stable shape.
        Map<String, BigDecimal> totalsByType = new LinkedHashMap<>();
        for (TransactionType type : TransactionType.values()) {
            totalsByType.put(type.name(), BigDecimal.ZERO);
        }
        for (FinancialTransaction tx : transactions) {
            BigDecimal amount = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
            if (tx.getTransactionType() != null) {
                totalsByType.merge(tx.getTransactionType().name(), amount, BigDecimal::add);
            }
        }

        // Payment method is stored on sales (financial transactions have no payment method).
        Map<String, BigDecimal> salesByPaymentMethod = new LinkedHashMap<>();
        for (PaymentMethod method : PaymentMethod.values()) {
            salesByPaymentMethod.put(method.name(), BigDecimal.ZERO);
        }
        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        if (scope.isPresent()) {
            Specification<Sale> inRange = (root, query, cb) -> cb.and(
                    cb.greaterThanOrEqualTo(root.get("saleDate"), startInclusive),
                    cb.lessThan(root.get("saleDate"), endExclusive));
            for (Sale sale : saleRepository.findAll(inRange.and(SaleServiceImpl.scopeSpec(scope.get())))) {
                if (sale.getPaymentMethod() != null && sale.getSalePrice() != null) {
                    salesByPaymentMethod.merge(sale.getPaymentMethod().name(), sale.getSalePrice(), BigDecimal::add);
                }
            }
        } else {
            for (Object[] row : saleRepository.sumSalePriceByPaymentMethod(startInclusive, endExclusive)) {
                if (row[0] instanceof PaymentMethod method && row[1] instanceof BigDecimal total) {
                    salesByPaymentMethod.put(method.name(), total);
                }
            }
        }

        log.info("Retrieved financial summary ({} transactions)", transactions.size());
        return FinancialSummaryResponse.builder()
                .startDate(startDate)
                .endDate(endDate)
                .totalsByType(totalsByType)
                .salesByPaymentMethod(salesByPaymentMethod)
                .transactionCount(transactions.size())
                .build();
    }

    private PageResponse<FinancialTransactionResponse> buildPageResponse(Page<FinancialTransaction> page) {
        List<FinancialTransactionResponse> content = financialTransactionMapper.toResponseList(page.getContent());

        return PageResponse.<FinancialTransactionResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }

    /**
     * Links the car or the motorcycle from the request (never both), which must be in the employee's scope.
     * Without one, a new row belongs to no vehicle (rent, salaries) and an existing row keeps its own.
     */
    private void applyVehicle(FinancialTransaction transaction, FinancialTransactionRequest request) {
        if (request.getCarId() != null && request.getMotorcycleId() != null) {
            throw new BusinessException("Transaction can only reference one vehicle (car or motorcycle)",
                    "MULTIPLE_VEHICLES");
        }
        if (request.getCarId() != null) {
            Car car = carRepository.findById(request.getCarId())
                    .orElseThrow(() -> new ResourceNotFoundException("Car", "id", request.getCarId()));
            dataScopeFilter.check(scope -> scope.allowsVehicle(car, null), null, null);
            transaction.setCar(car);
            transaction.setMotorcycle(null);
            transaction.setVehicleType(VehicleType.CAR);
        } else if (request.getMotorcycleId() != null) {
            Motorcycle motorcycle = motorcycleRepository.findById(request.getMotorcycleId())
                    .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", request.getMotorcycleId()));
            dataScopeFilter.check(scope -> scope.allowsVehicle(null, motorcycle), null, null);
            transaction.setMotorcycle(motorcycle);
            transaction.setCar(null);
            transaction.setVehicleType(VehicleType.MOTORCYCLE);
        }
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }
    // ---- data scope ----

    /** Ledger rows follow their vehicle's location; rows tied to no vehicle are not location-bound. */
    public static Specification<FinancialTransaction> scopeSpec(ScopeContext scope) {
        return ScopeSpecifications.vehicleLocation(scope, "car", "motorcycle");
    }

    private Specification<FinancialTransaction> scoped(Specification<FinancialTransaction> criteria) {
        return dataScopeFilter.restriction().map(scope -> criteria.and(scopeSpec(scope))).orElse(criteria);
    }

    private void assertInScope(FinancialTransaction transaction) {
        dataScopeFilter.check(scope -> scope.allowsVehicle(transaction.getCar(), transaction.getMotorcycle()),
                ResourceType.TRANSACTION, transaction.getId());
    }
}
