package com.wheelshiftpro.service.dashboard;

import java.util.TreeMap;
import java.util.LongSummaryStatistics;
import java.util.Comparator;
import java.time.temporal.ChronoUnit;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarInspection;
import com.wheelshiftpro.entity.CarMovement;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleInspection;
import com.wheelshiftpro.entity.MotorcycleMovement;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.repository.CarMovementRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.MotorcycleMovementRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.impl.CarInspectionServiceImpl;
import com.wheelshiftpro.service.impl.FinancialTransactionServiceImpl;
import com.wheelshiftpro.service.impl.MotorcycleInspectionServiceImpl;
import com.wheelshiftpro.service.impl.ReservationServiceImpl;
import com.wheelshiftpro.service.impl.SaleServiceImpl;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every database read behind the dashboards (issue 032). Figures are computed by the database — {@code COUNT},
 * {@code SUM}, {@code GROUP BY} — and row lists are bounded, sorted pages, so a dashboard runs a fixed number of
 * queries whatever the size of the history. Every method applies the caller's data scope ({@code scope}, null =
 * unrestricted) with the same specifications as the modules themselves.
 */
@Component
public class DashboardQueries {

    /** Storage locations are configuration (tens of rows); dashboards read at most this many. */
    static final int MAX_LOCATIONS = 1000;

    @PersistenceContext
    private EntityManager em;

    private final SaleRepository saleRepository;
    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final ReservationRepository reservationRepository;
    private final EmployeeRepository employeeRepository;
    private final StorageLocationRepository storageLocationRepository;
    private final CarMovementRepository carMovementRepository;
    private final MotorcycleMovementRepository motorcycleMovementRepository;

    @org.springframework.beans.factory.annotation.Autowired
    public DashboardQueries(SaleRepository saleRepository, CarRepository carRepository,
                            MotorcycleRepository motorcycleRepository, ReservationRepository reservationRepository,
                            EmployeeRepository employeeRepository, StorageLocationRepository storageLocationRepository,
                            CarMovementRepository carMovementRepository,
                            MotorcycleMovementRepository motorcycleMovementRepository) {
        this.saleRepository = saleRepository;
        this.carRepository = carRepository;
        this.motorcycleRepository = motorcycleRepository;
        this.reservationRepository = reservationRepository;
        this.employeeRepository = employeeRepository;
        this.storageLocationRepository = storageLocationRepository;
        this.carMovementRepository = carMovementRepository;
        this.motorcycleMovementRepository = motorcycleMovementRepository;
    }

    /** For tests that build the queries on a hand-made EntityManager (outside a Spring context). */
    public DashboardQueries(EntityManager em, SaleRepository saleRepository, CarRepository carRepository,
                     MotorcycleRepository motorcycleRepository, ReservationRepository reservationRepository,
                     EmployeeRepository employeeRepository, StorageLocationRepository storageLocationRepository,
                     CarMovementRepository carMovementRepository,
                     MotorcycleMovementRepository motorcycleMovementRepository) {
        this(saleRepository, carRepository, motorcycleRepository, reservationRepository, employeeRepository,
                storageLocationRepository, carMovementRepository, motorcycleMovementRepository);
        this.em = em;
    }

    // ── result types ───────────────────────────────────────────────────────────

    /** Count and sums of a set of sales. */
    public record SaleTotals(long count, BigDecimal revenue, BigDecimal commission) {
        public static final SaleTotals EMPTY = new SaleTotals(0, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    /** One employee's sales in a period. */
    public record EmployeeSales(Long employeeId, String name, String position, long count,
                                BigDecimal revenue, BigDecimal commission) {
    }

    /** Totals over all visible sales for the profitability widget. */
    public record ProfitTotals(long count, BigDecimal revenue, BigDecimal purchaseCost, Double avgMargin) {
    }

    /** One employee's inspections of one vehicle type. */
    public record InspectionStats(long total, long thisMonth, long withResult, long passed,
                                  long withCost, BigDecimal costSum) {
    }

    /** How long sold vehicles were in stock; the categories are null when there are not enough sales to compare. */
    public record Turnover(Double avgDays, String fastestCategory, String slowestCategory) {
        public static final Turnover NONE = new Turnover(null, null, null);
    }

    // ── sales ──────────────────────────────────────────────────────────────────

    private Specification<Sale> saleScope(ScopeContext scope, boolean ownerScope) {
        return scope == null ? ScopeSpecifications.all()
                : ownerScope ? SaleServiceImpl.scopeSpec(scope)
                : ScopeSpecifications.vehicleLocation(scope, "car", "motorcycle");
    }

    /**
     * Sales with {@code saleDate} in {@code [from, to)} (null bound = open), optionally of one employee.
     *
     * @param ownerScope true: the full sale scope (location + ASSIGNMENT/DEPARTMENT); false: location only (the
     *                   employee's own sales)
     */
    public SaleTotals saleTotals(ScopeContext scope, LocalDateTime from, LocalDateTime to, Long employeeId,
                                 boolean ownerScope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Sale> sale = q.from(Sale.class);
        q.select(cb.tuple(cb.count(sale), cb.sum(sale.<BigDecimal>get("salePrice")),
                cb.sum(sale.<BigDecimal>get("totalCommission"))));
        q.where(salePredicates(scope, ownerScope, sale, q, cb, from, to, employeeId));
        Tuple t = em.createQuery(q).getSingleResult();
        return new SaleTotals(longOf(t.get(0)), decimalOf(t.get(1)), decimalOf(t.get(2)));
    }

    /** Sale count and revenue per month (1–12) of {@code year}, optionally of one employee. */
    public Map<Integer, SaleTotals> salesByMonth(ScopeContext scope, int year, Long employeeId) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Sale> sale = q.from(Sale.class);
        Expression<Integer> month = cb.function("month", Integer.class, sale.get("saleDate"));
        q.select(cb.tuple(month, cb.count(sale), cb.sum(sale.<BigDecimal>get("salePrice")),
                cb.sum(sale.<BigDecimal>get("totalCommission"))));
        q.where(salePredicates(scope, true, sale, q, cb, LocalDate.of(year, 1, 1).atStartOfDay(),
                LocalDate.of(year + 1, 1, 1).atStartOfDay(), employeeId));
        q.groupBy(month);
        Map<Integer, SaleTotals> byMonth = new LinkedHashMap<>();
        for (Tuple t : em.createQuery(q).getResultList()) {
            byMonth.put(((Number) t.get(0)).intValue(),
                    new SaleTotals(longOf(t.get(1)), decimalOf(t.get(2)), decimalOf(t.get(3))));
        }
        return byMonth;
    }

    /** The {@code limit} employees with the most sales since {@code from} (count, then revenue). */
    public List<EmployeeSales> topSellers(ScopeContext scope, LocalDateTime from, int limit) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Sale> sale = q.from(Sale.class);
        Join<Sale, Employee> employee = sale.join("employee");
        Expression<Long> count = cb.count(sale);
        Expression<BigDecimal> revenue = cb.sum(sale.<BigDecimal>get("salePrice"));
        q.select(cb.tuple(employee.get("id"), employee.get("name"), employee.get("position"), count, revenue,
                cb.sum(sale.<BigDecimal>get("totalCommission"))));
        q.where(salePredicates(scope, true, sale, q, cb, from, null, null));
        q.groupBy(employee.get("id"), employee.get("name"), employee.get("position"));
        q.orderBy(cb.desc(count), cb.desc(revenue));
        List<EmployeeSales> result = new ArrayList<>();
        for (Tuple t : em.createQuery(q).setMaxResults(limit).getResultList()) {
            result.add(new EmployeeSales((Long) t.get(0), (String) t.get(1), (String) t.get(2), longOf(t.get(3)),
                    decimalOf(t.get(4)), decimalOf(t.get(5))));
        }
        return result;
    }

    /**
     * Profit totals over every visible sale: purchase cost is the sold vehicle's purchase price (0 when unknown).
     * The average margin covers sales whose purchase price is known and whose price is positive; a known purchase
     * price of 0 counts as a 0 % margin (the dashboard's long-standing rule).
     */
    public ProfitTotals profitTotals(ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Sale> sale = q.from(Sale.class);
        Expression<BigDecimal> price = sale.get("salePrice");
        Expression<BigDecimal> knownCost = purchasePrice(sale, cb);
        Expression<BigDecimal> cost = cb.coalesce(knownCost, BigDecimal.ZERO);
        q.select(cb.tuple(cb.count(sale), cb.sum(price), cb.sum(cost)));
        q.where(salePredicates(scope, true, sale, q, cb, null, null, null));
        Tuple totals = em.createQuery(q).getSingleResult();

        CriteriaQuery<Double> m = cb.createQuery(Double.class);
        Root<Sale> s2 = m.from(Sale.class);
        Expression<BigDecimal> p2 = s2.get("salePrice");
        Expression<BigDecimal> c2 = purchasePrice(s2, cb);
        Expression<Double> ratio = cb.toDouble(cb.prod(cb.quot(cb.diff(p2, c2), p2), 100));
        Expression<Double> margin = cb.<Double>selectCase()
                .when(cb.equal(c2, BigDecimal.ZERO), 0.0)
                .otherwise(ratio);
        m.select(cb.avg(margin));
        Predicate base = salePredicates(scope, true, s2, m, cb, null, null, null);
        m.where(cb.and(base, cb.isNotNull(c2), cb.greaterThan(p2, BigDecimal.ZERO)));
        Double avgMargin = em.createQuery(m).getSingleResult();

        return new ProfitTotals(longOf(totals.get(0)), decimalOf(totals.get(1)), decimalOf(totals.get(2)), avgMargin);
    }

    /** Car body type with the highest total profit (sale price − car purchase price); null without car sales. */
    public String bestBodyType(ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Sale> sale = q.from(Sale.class);
        Join<Object, Object> car = sale.join("car");
        Expression<String> bodyType = car.join("carModel").get("bodyType");
        Expression<BigDecimal> profit = cb.sum(cb.diff(sale.<BigDecimal>get("salePrice"),
                cb.coalesce(car.<BigDecimal>get("purchasePrice"), BigDecimal.ZERO)));
        q.select(cb.tuple(bodyType, profit));
        q.where(cb.and(salePredicates(scope, true, sale, q, cb, null, null, null), cb.isNotNull(bodyType)));
        q.groupBy(bodyType);
        q.orderBy(cb.desc(profit));
        List<Tuple> rows = em.createQuery(q).setMaxResults(1).getResultList();
        return rows.isEmpty() ? null : (String) rows.get(0).get(0);
    }

    /** The first {@code limit} visible sales (oldest first) for the per-vehicle profitability list. */
    public List<Sale> firstSales(ScopeContext scope, int limit) {
        return saleRepository.findAll(saleScope(scope, true), PageRequest.of(0, limit, Sort.by("id"))).getContent();
    }

    /**
     * Days from purchase to sale of the vehicles sold since {@code from}. Category = the car's body type, or
     * {@code MOTORCYCLE}; vehicles without a purchase date are left out.
     */
    public Turnover turnover(ScopeContext scope, LocalDateTime from) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Sale> sale = q.from(Sale.class);
        Join<Object, Object> car = sale.join("car", JoinType.LEFT);
        Join<Object, Object> motorcycle = sale.join("motorcycle", JoinType.LEFT);
        Expression<LocalDate> bought = cb.coalesce(car.<LocalDate>get("purchaseDate"),
                motorcycle.<LocalDate>get("purchaseDate"));
        Path<Long> motorcycleId = motorcycle.get("id");
        Path<String> bodyType = car.join("carModel", JoinType.LEFT).get("bodyType");
        q.select(cb.tuple(motorcycleId, bodyType, bought, sale.get("saleDate")));
        q.where(cb.and(salePredicates(scope, true, sale, q, cb, from, null, null), cb.isNotNull(bought)));

        LongSummaryStatistics all = new LongSummaryStatistics();
        Map<String, LongSummaryStatistics> byCategory = new TreeMap<>();
        for (Tuple t : em.createQuery(q).getResultList()) {
            long days = Math.max(0, ChronoUnit.DAYS.between((LocalDate) t.get(2),
                    ((LocalDateTime) t.get(3)).toLocalDate()));
            all.accept(days);
            String category = t.get(0) != null ? "MOTORCYCLE" : (String) t.get(1);
            if (category != null) {
                byCategory.computeIfAbsent(category, c -> new LongSummaryStatistics()).accept(days);
            }
        }
        if (all.getCount() == 0) {
            return Turnover.NONE;
        }
        Comparator<Map.Entry<String, LongSummaryStatistics>> byDays =
                Comparator.comparingDouble(e -> e.getValue().getAverage());
        boolean comparable = byCategory.size() > 1;
        return new Turnover(all.getAverage(),
                comparable ? byCategory.entrySet().stream().min(byDays).orElseThrow().getKey() : null,
                comparable ? byCategory.entrySet().stream().max(byDays).orElseThrow().getKey() : null);
    }

    private Predicate salePredicates(ScopeContext scope, boolean ownerScope, Root<Sale> sale, CriteriaQuery<?> q,
                                     CriteriaBuilder cb, LocalDateTime from, LocalDateTime to, Long employeeId) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(toPredicate(saleScope(scope, ownerScope), sale, q, cb));
        if (from != null) {
            predicates.add(cb.greaterThanOrEqualTo(sale.get("saleDate"), from));
        }
        if (to != null) {
            predicates.add(cb.lessThan(sale.get("saleDate"), to));
        }
        if (employeeId != null) {
            predicates.add(cb.equal(sale.get("employee").get("id"), employeeId));
        }
        return cb.and(predicates.toArray(new Predicate[0]));
    }

    /** The sold vehicle's purchase price (car, else motorcycle); null when unknown. */
    private static Expression<BigDecimal> purchasePrice(Root<Sale> sale, CriteriaBuilder cb) {
        Join<Object, Object> car = sale.join("car", JoinType.LEFT);
        Join<Object, Object> motorcycle = sale.join("motorcycle", JoinType.LEFT);
        return cb.coalesce(car.<BigDecimal>get("purchasePrice"), motorcycle.<BigDecimal>get("purchasePrice"));
    }

    // ── ledger ─────────────────────────────────────────────────────────────────

    private Specification<FinancialTransaction> transactionScope(ScopeContext scope) {
        return scope == null ? ScopeSpecifications.all() : FinancialTransactionServiceImpl.scopeSpec(scope);
    }

    /** Ledger amount per transaction type (types without rows are absent). */
    public Map<TransactionType, BigDecimal> amountByTransactionType(ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<FinancialTransaction> tx = q.from(FinancialTransaction.class);
        Path<TransactionType> type = tx.get("transactionType");
        q.select(cb.tuple(type, cb.sum(tx.<BigDecimal>get("amount"))));
        q.where(toPredicate(transactionScope(scope), tx, q, cb));
        q.groupBy(type);
        Map<TransactionType, BigDecimal> byType = new EnumMap<>(TransactionType.class);
        for (Tuple t : em.createQuery(q).getResultList()) {
            byType.put((TransactionType) t.get(0), decimalOf(t.get(1)));
        }
        return byType;
    }

    /** Ledger rows dated on or after {@code from}. */
    public long transactionsSince(ScopeContext scope, LocalDateTime from) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> q = cb.createQuery(Long.class);
        Root<FinancialTransaction> tx = q.from(FinancialTransaction.class);
        q.select(cb.count(tx));
        q.where(cb.and(toPredicate(transactionScope(scope), tx, q, cb),
                cb.greaterThanOrEqualTo(tx.get("transactionDate"), from)));
        return em.createQuery(q).getSingleResult();
    }

    // ── inspections ────────────────────────────────────────────────────────────

    /** One inspector's car inspections (since V38 car inspections record the inspector). */
    public InspectionStats carInspectionStats(ScopeContext scope, Long inspectorId, LocalDate monthStart) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<CarInspection> i = q.from(CarInspection.class);
        Path<Boolean> pass = i.get("inspectionPass");
        Path<BigDecimal> cost = i.get("estimatedRepairCost");
        q.select(cb.tuple(cb.count(i),
                countIf(cb, cb.greaterThanOrEqualTo(i.get("inspectionDate"), monthStart)),
                countIf(cb, cb.isNotNull(pass)),
                countIf(cb, cb.isTrue(pass)),
                countIf(cb, cb.isNotNull(cost)),
                cb.sum(cost)));
        Specification<CarInspection> spec = scope == null ? ScopeSpecifications.all() : CarInspectionServiceImpl.scopeSpec(scope);
        q.where(cb.and(toPredicate(spec, i, q, cb), cb.equal(i.get("inspector").get("id"), inspectorId)));
        Tuple t = em.createQuery(q).getSingleResult();
        return new InspectionStats(longOf(t.get(0)), longOf(t.get(1)), longOf(t.get(2)), longOf(t.get(3)),
                longOf(t.get(4)), decimalOf(t.get(5)));
    }

    /** One inspector's motorcycle inspections (every motorcycle inspection has a pass/fail result). */
    public InspectionStats motorcycleInspectionStats(ScopeContext scope, Long inspectorId, LocalDate monthStart) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<MotorcycleInspection> i = q.from(MotorcycleInspection.class);
        Path<BigDecimal> cost = i.get("estimatedRepairCost");
        q.select(cb.tuple(cb.count(i),
                countIf(cb, cb.greaterThanOrEqualTo(i.get("inspectionDate"), monthStart)),
                cb.count(i),
                countIf(cb, cb.isTrue(i.get("passed"))),
                countIf(cb, cb.isNotNull(cost)),
                cb.sum(cost)));
        Specification<MotorcycleInspection> spec = scope == null ? ScopeSpecifications.all()
                : MotorcycleInspectionServiceImpl.scopeSpec(scope);
        q.where(cb.and(toPredicate(spec, i, q, cb), cb.equal(i.get("inspector").get("id"), inspectorId)));
        Tuple t = em.createQuery(q).getSingleResult();
        return new InspectionStats(longOf(t.get(0)), longOf(t.get(1)), longOf(t.get(2)), longOf(t.get(3)),
                longOf(t.get(4)), decimalOf(t.get(5)));
    }

    /** Failed inspections of both types. */
    public long failedInspections(ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> cars = cb.createQuery(Long.class);
        Root<CarInspection> ci = cars.from(CarInspection.class);
        cars.select(cb.count(ci));
        Specification<CarInspection> carSpec = scope == null ? ScopeSpecifications.all() : CarInspectionServiceImpl.scopeSpec(scope);
        cars.where(cb.and(toPredicate(carSpec, ci, cars, cb), cb.isFalse(ci.get("inspectionPass"))));

        CriteriaQuery<Long> motos = cb.createQuery(Long.class);
        Root<MotorcycleInspection> mi = motos.from(MotorcycleInspection.class);
        motos.select(cb.count(mi));
        Specification<MotorcycleInspection> motoSpec = scope == null ? ScopeSpecifications.all()
                : MotorcycleInspectionServiceImpl.scopeSpec(scope);
        motos.where(cb.and(toPredicate(motoSpec, mi, motos, cb), cb.isFalse(mi.get("passed"))));

        return em.createQuery(cars).getSingleResult() + em.createQuery(motos).getSingleResult();
    }

    /** Vehicles in stock (cars and motorcycles) with no inspection on or after {@code cutoff}. */
    public long requiringInspection(ScopeContext scope, LocalDate cutoff) {
        return carRepository.count(this.<Car>vehicleScope(scope).and(CarInspectionServiceImpl.requiringInspection(cutoff)))
                + motorcycleRepository.count(this.<Motorcycle>vehicleScope(scope)
                        .and(MotorcycleInspectionServiceImpl.requiringInspection(cutoff)));
    }

    /** Those of {@link #requiringInspection} that were inspected before: their yearly inspection has lapsed. */
    public long lapsedInspections(ScopeContext scope, LocalDate cutoff) {
        return carRepository.count(this.<Car>vehicleScope(scope)
                        .and(CarInspectionServiceImpl.requiringInspection(cutoff))
                        .and(inspected(CarInspection.class, "car")))
                + motorcycleRepository.count(this.<Motorcycle>vehicleScope(scope)
                        .and(MotorcycleInspectionServiceImpl.requiringInspection(cutoff))
                        .and(inspected(MotorcycleInspection.class, "motorcycle")));
    }

    private static <V, I> Specification<V> inspected(Class<I> inspectionType, String vehicle) {
        return (root, q, cb) -> {
            Subquery<Long> any = q.subquery(Long.class);
            Root<I> inspection = any.from(inspectionType);
            any.select(inspection.<Long>get("id")).where(cb.equal(inspection.get(vehicle), root));
            return cb.exists(any);
        };
    }

    /** {@link #requiringInspection} per storage-location ID; locations without such vehicles are absent. */
    public Map<Long, Long> requiringInspectionByLocation(ScopeContext scope, LocalDate cutoff) {
        Map<Long, Long> byLocation = new LinkedHashMap<>();
        countByLocationId(Car.class, this.<Car>vehicleScope(scope)
                .and(CarInspectionServiceImpl.requiringInspection(cutoff)), byLocation);
        countByLocationId(Motorcycle.class, this.<Motorcycle>vehicleScope(scope)
                .and(MotorcycleInspectionServiceImpl.requiringInspection(cutoff)), byLocation);
        return byLocation;
    }

    private <T> void countByLocationId(Class<T> type, Specification<T> spec, Map<Long, Long> into) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<T> v = q.from(type);
        Path<Long> location = v.get("storageLocation").get("id");
        q.select(cb.tuple(location, cb.count(v)));
        q.where(cb.and(toPredicate(spec, v, q, cb), cb.isNotNull(location)));
        q.groupBy(location);
        em.createQuery(q).getResultList().forEach(t -> into.merge((Long) t.get(0), longOf(t.get(1)), Long::sum));
    }

    /** {@code INSPECTION} calendar events starting in {@code [from, to)} that the employee attends. */
    public long inspectionEventsOf(Long employeeId, LocalDateTime from, LocalDateTime to) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> q = cb.createQuery(Long.class);
        Root<Event> event = q.from(Event.class);
        q.select(cb.count(event));
        q.where(cb.equal(cb.upper(event.get("type")), "INSPECTION"),
                cb.equal(event.join("attendees").get("id"), employeeId),
                cb.greaterThanOrEqualTo(event.get("startTime"), from),
                cb.lessThan(event.get("startTime"), to));
        return em.createQuery(q).getSingleResult();
    }

    // ── inventory ──────────────────────────────────────────────────────────────

    private <T> Specification<T> vehicleScope(ScopeContext scope) {
        return ScopeSpecifications.vehicles(scope);
    }

    private static <T> Specification<T> statusIs(Object status) {
        return (r, q, cb) -> cb.equal(r.get("status"), status);
    }

    /** Selling-price value of AVAILABLE cars and motorcycles. */
    public BigDecimal availableValue(ScopeContext scope) {
        return sumAvailable(Car.class, CarStatus.AVAILABLE, scope).add(sumAvailable(Motorcycle.class, MotorcycleStatus.AVAILABLE, scope));
    }

    private <T> BigDecimal sumAvailable(Class<T> type, Object status, ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<BigDecimal> q = cb.createQuery(BigDecimal.class);
        Root<T> v = q.from(type);
        q.select(cb.sum(v.<BigDecimal>get("sellingPrice")));
        q.where(toPredicate(this.<T>vehicleScope(scope).and(statusIs(status)), v, q, cb));
        return decimalOf(em.createQuery(q).getSingleResult());
    }

    /**
     * Number of AVAILABLE vehicles (cars and motorcycles) per purchase date, for the average inventory age
     * (one row per distinct date, not per vehicle). Vehicles without a purchase date are left out.
     */
    public Map<LocalDate, Long> availablePurchaseDates(ScopeContext scope) {
        Map<LocalDate, Long> byDate = new LinkedHashMap<>();
        purchaseDates(Car.class, CarStatus.AVAILABLE, scope).forEach((d, n) -> byDate.merge(d, n, Long::sum));
        purchaseDates(Motorcycle.class, MotorcycleStatus.AVAILABLE, scope).forEach((d, n) -> byDate.merge(d, n, Long::sum));
        return byDate;
    }

    private <T> Map<LocalDate, Long> purchaseDates(Class<T> type, Object status, ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<T> v = q.from(type);
        Path<LocalDate> date = v.get("purchaseDate");
        q.select(cb.tuple(date, cb.count(v)));
        q.where(cb.and(toPredicate(this.<T>vehicleScope(scope).and(statusIs(status)), v, q, cb), cb.isNotNull(date)));
        q.groupBy(date);
        Map<LocalDate, Long> byDate = new LinkedHashMap<>();
        for (Tuple t : em.createQuery(q).getResultList()) {
            byDate.put((LocalDate) t.get(0), longOf(t.get(1)));
        }
        return byDate;
    }

    /** AVAILABLE cars bought on or after {@code since}. */
    public long availableCarsBoughtSince(ScopeContext scope, LocalDate since) {
        return carRepository.count(this.<Car>vehicleScope(scope).and(statusIs(CarStatus.AVAILABLE))
                .and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("purchaseDate"), since)));
    }

    /** AVAILABLE motorcycles bought on or after {@code since}. */
    public long availableMotorcyclesBoughtSince(ScopeContext scope, LocalDate since) {
        return motorcycleRepository.count(this.<Motorcycle>vehicleScope(scope).and(statusIs(MotorcycleStatus.AVAILABLE))
                .and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("purchaseDate"), since)));
    }

    /** The first {@code limit} AVAILABLE cars (by id). */
    public List<Car> availableCars(ScopeContext scope, int limit) {
        return carRepository.findAll(this.<Car>vehicleScope(scope).and(statusIs(CarStatus.AVAILABLE)),
                PageRequest.of(0, limit, Sort.by("id"))).getContent();
    }

    /** The first {@code limit} AVAILABLE motorcycles (by id). */
    public List<Motorcycle> availableMotorcycles(ScopeContext scope, int limit) {
        return motorcycleRepository.findAll(this.<Motorcycle>vehicleScope(scope).and(statusIs(MotorcycleStatus.AVAILABLE)),
                PageRequest.of(0, limit, Sort.by("id"))).getContent();
    }

    /** The {@code limit} longest-held AVAILABLE cars bought before {@code cutoff}. */
    public List<Car> agingCars(ScopeContext scope, LocalDate cutoff, int limit) {
        return carRepository.findAll(this.<Car>vehicleScope(scope).and(statusIs(CarStatus.AVAILABLE))
                        .and((r, q, cb) -> cb.lessThan(r.get("purchaseDate"), cutoff)),
                PageRequest.of(0, limit, Sort.by("purchaseDate", "id"))).getContent();
    }

    /** The {@code limit} longest-held AVAILABLE motorcycles bought before {@code cutoff}. */
    public List<Motorcycle> agingMotorcycles(ScopeContext scope, LocalDate cutoff, int limit) {
        return motorcycleRepository.findAll(this.<Motorcycle>vehicleScope(scope).and(statusIs(MotorcycleStatus.AVAILABLE))
                        .and((r, q, cb) -> cb.lessThan(r.get("purchaseDate"), cutoff)),
                PageRequest.of(0, limit, Sort.by("purchaseDate", "id"))).getContent();
    }

    /** Cars and motorcycles in MAINTENANCE per storage-location name ("Unassigned" without a location). */
    public Map<String, Long> maintenanceByLocation(ScopeContext scope) {
        Map<String, Long> byLocation = new LinkedHashMap<>();
        countByLocation(Car.class, CarStatus.MAINTENANCE, scope).forEach((k, v) -> byLocation.merge(k, v, Long::sum));
        countByLocation(Motorcycle.class, MotorcycleStatus.MAINTENANCE, scope).forEach((k, v) -> byLocation.merge(k, v, Long::sum));
        return byLocation;
    }

    private <T> Map<String, Long> countByLocation(Class<T> type, Object status, ScopeContext scope) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<T> v = q.from(type);
        Path<String> name = v.join("storageLocation", JoinType.LEFT).get("name");
        q.select(cb.tuple(name, cb.count(v)));
        q.where(toPredicate(this.<T>vehicleScope(scope).and(statusIs(status)), v, q, cb));
        q.groupBy(name);
        Map<String, Long> byName = new LinkedHashMap<>();
        for (Tuple t : em.createQuery(q).getResultList()) {
            String key = t.get(0) != null ? (String) t.get(0) : "Unassigned";
            byName.merge(key, longOf(t.get(1)), Long::sum);
        }
        return byName;
    }

    /** Storage locations in scope (by name, at most {@value #MAX_LOCATIONS}). */
    public List<StorageLocation> locations(ScopeContext scope) {
        return storageLocationRepository.findAll(ScopeSpecifications.storageLocations(scope),
                PageRequest.of(0, MAX_LOCATIONS, Sort.by("name"))).getContent();
    }

    // ── reservations, employees, movements ─────────────────────────────────────

    private Specification<Reservation> reservationScope(ScopeContext scope) {
        return scope == null ? ScopeSpecifications.all() : ReservationServiceImpl.scopeSpec(scope);
    }

    /** Reservations of {@code status} expiring before {@code before}. */
    public long reservationsExpiringBefore(ScopeContext scope, ReservationStatus status, LocalDateTime before) {
        return reservationRepository.count(reservationScope(scope).and(statusIs(status))
                .and((r, q, cb) -> cb.lessThan(r.get("expiryDate"), before)));
    }

    /** Active (PENDING/CONFIRMED) reservations of clients who have an inquiry assigned to {@code employeeId}. */
    public long activeReservationsOfClientsOf(ScopeContext scope, Long employeeId) {
        return reservationRepository.count(reservationScope(scope)
                .and((r, q, cb) -> r.get("status").in(ReservationStatus.PENDING, ReservationStatus.CONFIRMED))
                .and((r, q, cb) -> {
                    Subquery<Long> clients = q.subquery(Long.class);
                    Root<Inquiry> inquiry = clients.from(Inquiry.class);
                    clients.select(inquiry.get("client").get("id"))
                            .where(cb.equal(inquiry.get("assignedEmployee").get("id"), employeeId));
                    return r.get("client").get("id").in(clients);
                }));
    }

    /** The employee's assigned inquiries per status (location scope applies). */
    public Map<String, Long> assignedInquiriesByStatus(ScopeContext scope, Long employeeId) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> q = cb.createTupleQuery();
        Root<Inquiry> inquiry = q.from(Inquiry.class);
        Path<Object> status = inquiry.get("status");
        q.select(cb.tuple(status, cb.count(inquiry)));
        Specification<Inquiry> spec = ScopeSpecifications.vehicleLocation(scope, "car", "motorcycle");
        q.where(cb.and(toPredicate(spec, inquiry, q, cb),
                cb.equal(inquiry.get("assignedEmployee").get("id"), employeeId)));
        q.groupBy(status);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (Tuple t : em.createQuery(q).getResultList()) {
            byStatus.put(((Enum<?>) t.get(0)).name(), longOf(t.get(1)));
        }
        return byStatus;
    }

    /**
     * The employee's OPEN and IN_PROGRESS inquiries with a follow-up date on or before {@code day} (so including
     * the ones that are late).
     */
    public long followUpsDue(ScopeContext scope, Long employeeId, LocalDate day) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> q = cb.createQuery(Long.class);
        Root<Inquiry> inquiry = q.from(Inquiry.class);
        q.select(cb.count(inquiry));
        Specification<Inquiry> spec = ScopeSpecifications.vehicleLocation(scope, "car", "motorcycle");
        q.where(cb.and(toPredicate(spec, inquiry, q, cb),
                cb.equal(inquiry.get("assignedEmployee").get("id"), employeeId),
                inquiry.get("status").in(InquiryStatus.OPEN, InquiryStatus.IN_PROGRESS),
                cb.lessThanOrEqualTo(inquiry.get("followUpDate"), day)));
        return em.createQuery(q).getSingleResult();
    }

    /** Active (PENDING/CONFIRMED) reservations with a deposit that has not been paid. */
    public long unpaidDeposits(ScopeContext scope) {
        return reservationRepository.count(reservationScope(scope)
                .and((r, q, cb) -> cb.and(
                        r.get("status").in(ReservationStatus.PENDING, ReservationStatus.CONFIRMED),
                        cb.greaterThan(r.get("depositAmount"), BigDecimal.ZERO),
                        cb.or(cb.isNull(r.get("depositPaid")), cb.isFalse(r.get("depositPaid"))))));
    }

    /** Employees (of {@code status}, null = all) in the DEPARTMENT scope. */
    public long employeeCount(ScopeContext scope, EmployeeStatus status) {
        Specification<Employee> spec = ScopeSpecifications.employeeDirectory(scope, -1L);
        if (status != null) {
            spec = spec.and(statusIs(status));
        }
        return employeeRepository.count(spec);
    }

    /** Car movements since {@code since} of cars in scope. */
    public long carMovementsSince(ScopeContext scope, LocalDateTime since) {
        return carMovementRepository.count(carMovementScope(scope).and(movedSince(since)));
    }

    /** Motorcycle movements since {@code since} of motorcycles in scope. */
    public long motorcycleMovementsSince(ScopeContext scope, LocalDateTime since) {
        return motorcycleMovementRepository.count(motorcycleMovementScope(scope).and(movedSince(since)));
    }

    /** The latest {@code limit} car movements since {@code since}. */
    public List<CarMovement> recentCarMovements(ScopeContext scope, LocalDateTime since, int limit) {
        return carMovementRepository.findAll(carMovementScope(scope).and(movedSince(since)),
                PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "movedAt"))).getContent();
    }

    /** The latest {@code limit} motorcycle movements since {@code since}. */
    public List<MotorcycleMovement> recentMotorcycleMovements(ScopeContext scope, LocalDateTime since, int limit) {
        return motorcycleMovementRepository.findAll(motorcycleMovementScope(scope).and(movedSince(since)),
                PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "movedAt"))).getContent();
    }

    private static Specification<CarMovement> carMovementScope(ScopeContext scope) {
        return ScopeSpecifications.vehicleLocation(scope, "car", null);
    }

    private static Specification<MotorcycleMovement> motorcycleMovementScope(ScopeContext scope) {
        return ScopeSpecifications.vehicleLocation(scope, null, "motorcycle");
    }

    private static <T> Specification<T> movedSince(LocalDateTime since) {
        return (r, q, cb) -> cb.greaterThanOrEqualTo(r.get("movedAt"), since);
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private static <T> Predicate toPredicate(Specification<T> spec, Root<T> root, CriteriaQuery<?> q, CriteriaBuilder cb) {
        Predicate p = spec.toPredicate(root, q, cb);
        return p != null ? p : cb.conjunction();
    }

    private static Expression<Long> countIf(CriteriaBuilder cb, Predicate condition) {
        return cb.sum(cb.<Long>selectCase().when(condition, 1L).otherwise(0L));
    }

    private static long longOf(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    private static BigDecimal decimalOf(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal d ? d : new BigDecimal(value.toString());
    }
}
