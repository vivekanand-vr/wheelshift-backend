package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.BaseEntity;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.rbac.DepartmentScope;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the data-scope {@code Specification}s against a real database (in-memory H2, schema generated from
 * the entities), so the joins, subqueries and count queries are checked by Hibernate, not by mocks.
 *
 * <p>Fixture: two locations; car C1 at L1, car C2 at L2, car C3 with no location, motorcycle M1 at L2;
 * employee E1 (department "Sales") and E2 ("Finance"); clients K1 (inquiry assigned to E1), K2 (sale by E2),
 * K3 (nothing yet), K4 (sale by E1).
 */
@DisplayName("Data-scope specifications against a real database")
class ScopeSpecificationsJpaTest {

    private static LocalContainerEntityManagerFactoryBean factoryBean;
    private static EntityManagerFactory emf;

    private EntityManager em;
    private SaleRepository sales;
    private ReservationRepository reservations;
    private ClientRepository clients;
    private FinancialTransactionRepository transactions;
    private CarRepository cars;
    private EventRepository events;
    private InquiryRepository inquiries;
    private EmployeeRepository employees;
    private StorageLocationRepository locations;

    private StorageLocation l1, l2;
    private Car c1, c2, c3;
    private Motorcycle m1;
    private Employee e1, e2;
    private Client k1, k2, k3, k4;
    private Sale s1, s2;
    private FinancialTransaction t1, t2, t3;
    private Reservation r1, r2;
    private Event ev1, ev2;
    private Inquiry i1;

    @BeforeAll
    static void boot() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:scopes;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE,YEAR,MONTH,DAY", "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("com.wheelshiftpro.entity");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.dialect", "org.hibernate.dialect.H2Dialect",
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
        sales = factory.getRepository(SaleRepository.class);
        reservations = factory.getRepository(ReservationRepository.class);
        clients = factory.getRepository(ClientRepository.class);
        transactions = factory.getRepository(FinancialTransactionRepository.class);
        cars = factory.getRepository(CarRepository.class);
        events = factory.getRepository(EventRepository.class);
        inquiries = factory.getRepository(InquiryRepository.class);
        employees = factory.getRepository(EmployeeRepository.class);
        locations = factory.getRepository(StorageLocationRepository.class);

        em.getTransaction().begin();
        l1 = persist(StorageLocation.builder().name("North").address("1 North St").totalCapacity(10).build());
        l2 = persist(StorageLocation.builder().name("South").address("1 South St").totalCapacity(10).build());
        CarModel carModel = persist(CarModel.builder().make("Toyota").model("Corolla").variant("LE").build());
        c1 = persist(Car.builder().carModel(carModel).vinNumber("VIN00000000000001").year(2020).storageLocation(l1).build());
        c2 = persist(Car.builder().carModel(carModel).vinNumber("VIN00000000000002").year(2021).storageLocation(l2).build());
        c3 = persist(Car.builder().carModel(carModel).vinNumber("VIN00000000000003").year(2022).build());
        MotorcycleModel bikeModel = persist(MotorcycleModel.builder().make("Honda").model("CB500").year(2022).build());
        m1 = persist(Motorcycle.builder().vinNumber("MOTO0000000000001").motorcycleModel(bikeModel).manufactureYear(2022)
                .purchasePrice(new BigDecimal("5000")).purchaseDate(LocalDate.now()).storageLocation(l2).build());
        e1 = persist(Employee.builder().name("Rep One").email("e1@test").passwordHash("x").department("Sales ").build());
        e2 = persist(Employee.builder().name("Rep Two").email("e2@test").passwordHash("x").department("Finance").build());
        k1 = persist(Client.builder().name("K1").email("k1@test").build());
        k2 = persist(Client.builder().name("K2").email("k2@test").build());
        k3 = persist(Client.builder().name("K3").email("k3@test").build());
        k4 = persist(Client.builder().name("K4").email("k4@test").build());
        i1 = persist(Inquiry.builder().client(k1).assignedEmployee(e1).car(c2).build());
        s1 = persist(Sale.builder().car(c1).vehicleType(VehicleType.CAR).client(k4).employee(e1)
                .saleDate(LocalDateTime.now()).salePrice(new BigDecimal("10000")).build());
        s2 = persist(Sale.builder().motorcycle(m1).vehicleType(VehicleType.MOTORCYCLE).client(k2).employee(e2)
                .saleDate(LocalDateTime.now()).salePrice(new BigDecimal("6000")).build());
        t1 = persist(tx(c1, null));
        t2 = persist(tx(null, null));
        t3 = persist(tx(null, m1));
        r1 = persist(Reservation.builder().car(c2).client(k1).reservationDate(LocalDateTime.now())
                .expiryDate(LocalDateTime.now().plusDays(3)).build());
        r2 = persist(Reservation.builder().car(c1).client(k2).reservationDate(LocalDateTime.now())
                .expiryDate(LocalDateTime.now().plusDays(3)).build());
        ev1 = persist(Event.builder().type("VIEWING").startTime(LocalDateTime.now()).car(c2)
                .attendees(new HashSet<>(Set.of(e1))).build());
        ev2 = persist(Event.builder().type("MEETING").startTime(LocalDateTime.now())
                .attendees(new HashSet<>(Set.of(e2))).build());
        em.flush();
        em.clear();
    }

    @AfterEach
    void rollback() {
        em.getTransaction().rollback();
        em.close();
    }

    private static FinancialTransaction tx(Car car, Motorcycle motorcycle) {
        return FinancialTransaction.builder().car(car).motorcycle(motorcycle)
                .vehicleType(motorcycle != null ? VehicleType.MOTORCYCLE : VehicleType.CAR)
                .transactionType(TransactionType.FEE).amount(BigDecimal.TEN).transactionDate(LocalDateTime.now()).build();
    }

    private <T> T persist(T entity) {
        if (entity instanceof BaseEntity base) {
            base.setCreatedAt(LocalDateTime.now());
        }
        em.persist(entity);
        return entity;
    }

    private static ScopeContext onlyLocation(Long id) {
        return new ScopeContext(new LocationScope(Set.of(id), Set.of()), null, null);
    }

    private static <T> List<Long> ids(List<T> rows, Function<T, Long> id) {
        return rows.stream().map(id).sorted().toList();
    }

    private static List<Long> sorted(Long... ids) {
        return java.util.Arrays.stream(ids).sorted().toList();
    }

    @Test
    @DisplayName("LOCATION include: vehicle-linked rows follow the vehicle; rows with no vehicle stay visible")
    void locationInclude() {
        ScopeContext scope = onlyLocation(l1.getId());

        assertThat(ids(cars.findAll(ScopeSpecifications.vehicles(scope)), Car::getId)).containsExactly(c1.getId());
        assertThat(ids(sales.findAll(SaleServiceImpl.scopeSpec(scope)), Sale::getId)).containsExactly(s1.getId());
        assertThat(ids(transactions.findAll(FinancialTransactionServiceImpl.scopeSpec(scope)), FinancialTransaction::getId))
                .isEqualTo(sorted(t1.getId(), t2.getId()));
        assertThat(ids(reservations.findAll(ReservationServiceImpl.scopeSpec(scope)), Reservation::getId))
                .containsExactly(r2.getId());
        assertThat(ids(events.findAll(EventServiceImpl.scopeSpec(scope)), Event::getId)).containsExactly(ev2.getId());
        assertThat(ids(inquiries.findAll(InquiryServiceImpl.scopeSpec(scope)), Inquiry::getId)).isEmpty();
        assertThat(ids(locations.findAll(ScopeSpecifications.storageLocations(scope)), StorageLocation::getId))
                .containsExactly(l1.getId());
    }

    @Test
    @DisplayName("LOCATION exclude only: a vehicle without a location stays visible; the excluded one does not")
    void locationExcludeOnly() {
        ScopeContext scope = new ScopeContext(new LocationScope(Set.of(), Set.of(l2.getId())), null, null);

        assertThat(ids(cars.findAll(ScopeSpecifications.vehicles(scope)), Car::getId)).isEqualTo(sorted(c1.getId(), c3.getId()));
        assertThat(ids(sales.findAll(SaleServiceImpl.scopeSpec(scope)), Sale::getId)).containsExactly(s1.getId());
    }

    @Test
    @DisplayName("ASSIGNMENT: own sales, inquiries and events; the employee's clients plus unclaimed ones")
    void assignment() {
        ScopeContext scope = new ScopeContext(null, e1.getId(), null);

        assertThat(ids(sales.findAll(SaleServiceImpl.scopeSpec(scope)), Sale::getId)).containsExactly(s1.getId());
        assertThat(ids(inquiries.findAll(InquiryServiceImpl.scopeSpec(scope)), Inquiry::getId)).containsExactly(i1.getId());
        assertThat(ids(events.findAll(EventServiceImpl.scopeSpec(scope)), Event::getId)).containsExactly(ev1.getId());
        assertThat(ids(clients.findAll(ScopeSpecifications.clients(scope)), Client::getId))
                .isEqualTo(sorted(k1.getId(), k3.getId(), k4.getId()));
        assertThat(ids(reservations.findAll(ReservationServiceImpl.scopeSpec(scope)), Reservation::getId))
                .containsExactly(r1.getId());
    }

    @Test
    @DisplayName("DEPARTMENT: owners must be in the department (case/space-insensitive); the directory always shows yourself")
    void department() {
        ScopeContext scope = new ScopeContext(null, null, new DepartmentScope(Set.of("SALES"), Set.of()));

        assertThat(ids(sales.findAll(SaleServiceImpl.scopeSpec(scope)), Sale::getId)).containsExactly(s1.getId());
        assertThat(ids(employees.findAll(ScopeSpecifications.employeeDirectory(scope, e2.getId())), Employee::getId))
                .isEqualTo(sorted(e1.getId(), e2.getId()));
        assertThat(ids(employees.findAll(ScopeSpecifications.employeeDirectory(scope, -1L)), Employee::getId))
                .containsExactly(e1.getId());
    }

    @Test
    @DisplayName("scoped paging: the count query works with joins and subqueries")
    void pagedCounts() {
        ScopeContext scope = new ScopeContext(new LocationScope(Set.of(l1.getId()), Set.of()), e1.getId(),
                new DepartmentScope(Set.of("sales"), Set.of()));

        Page<Sale> salePage = sales.findAll(SaleServiceImpl.scopeSpec(scope), PageRequest.of(0, 1));
        Page<Client> clientPage = clients.findAll(ScopeSpecifications.clients(scope), PageRequest.of(0, 1));
        Page<Reservation> reservationPage = reservations.findAll(ReservationServiceImpl.scopeSpec(scope), PageRequest.of(0, 5));

        assertThat(salePage.getTotalElements()).isEqualTo(1);
        assertThat(clientPage.getTotalElements()).isEqualTo(3);
        assertThat(reservationPage.getTotalElements()).isZero(); // r1 is at L2, r2's client K2 is not E1's
        assertThat(clients.exists(ScopeSpecifications.<Client>clients(scope)
                .and((r, q, cb) -> cb.equal(r.get("id"), k2.getId())))).isFalse();
    }
}
