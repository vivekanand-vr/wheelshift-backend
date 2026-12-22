package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.EventRequest;
import com.wheelshiftpro.dto.request.FinancialTransactionRequest;
import com.wheelshiftpro.dto.response.EventResponse;
import com.wheelshiftpro.dto.response.FinancialTransactionResponse;
import com.wheelshiftpro.entity.BaseEntity;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.mapper.EventMapper;
import com.wheelshiftpro.mapper.FinancialTransactionMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Interceptor;
import org.hibernate.type.Type;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Events and ledger rows with a car, a motorcycle or no vehicle, written through a real EntityManager with the
 * real mappers. (With mocked repositories a mapper that attached an empty, id-less vehicle went unnoticed.)
 */
@DisplayName("Events and transactions with an optional vehicle (JPA)")
class OptionalVehicleJpaTest {

    private static LocalContainerEntityManagerFactoryBean factoryBean;
    private static EntityManagerFactory emf;

    private EntityManager em;
    private EventServiceImpl events;
    private FinancialTransactionServiceImpl transactions;
    private Car car, otherCar;
    private Motorcycle motorcycle;

    @BeforeAll
    static void boot() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:optionalvehicle;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE,YEAR,MONTH,DAY", "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("com.wheelshiftpro.entity");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.dialect", "org.hibernate.dialect.H2Dialect",
                "hibernate.session_factory.interceptor", new CreatedAtInterceptor()));
        factoryBean.afterPropertiesSet();
        emf = factoryBean.getObject();
    }

    /** Stands in for Spring Data auditing ({@code created_at} is NOT NULL), which needs a Spring context. */
    static class CreatedAtInterceptor implements Interceptor {
        @Override
        public boolean onPersist(Object entity, Object id, Object[] state, String[] names, Type[] types) {
            int i = Arrays.asList(names).indexOf("createdAt");
            if (i >= 0 && state[i] == null) {
                state[i] = LocalDateTime.now();
                return true;
            }
            return false;
        }
    }

    @AfterAll
    static void shutdown() {
        factoryBean.destroy();
    }

    @BeforeEach
    void seed() {
        em = emf.createEntityManager();
        JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
        CarRepository cars = factory.getRepository(CarRepository.class);
        MotorcycleRepository motorcycles = factory.getRepository(MotorcycleRepository.class);
        EmployeeRepository employees = factory.getRepository(EmployeeRepository.class);
        events = new EventServiceImpl(factory.getRepository(EventRepository.class), cars, motorcycles, employees,
                factory.getRepository(ClientRepository.class), Mappers.getMapper(EventMapper.class),
                mock(AuditService.class), mock(DataScopeFilter.class));
        transactions = new FinancialTransactionServiceImpl(factory.getRepository(FinancialTransactionRepository.class),
                Mappers.getMapper(FinancialTransactionMapper.class), cars, motorcycles, employees,
                factory.getRepository(SaleRepository.class), mock(AuditService.class), mock(DataScopeFilter.class));

        em.getTransaction().begin();
        CarModel model = persist(CarModel.builder().make("Toyota").model("Corolla").variant("LE").build());
        MotorcycleModel bike = persist(MotorcycleModel.builder().make("Honda").model("CB350").year(2023).build());
        car = persist(car(model, "CARVIN00000000001"));
        otherCar = persist(car(model, "CARVIN00000000002"));
        motorcycle = persist(Motorcycle.builder().motorcycleModel(bike).vinNumber("MOTOVIN0000000001")
                .manufactureYear(2023).status(MotorcycleStatus.AVAILABLE)
                .purchasePrice(new BigDecimal("4000")).purchaseDate(LocalDate.now()).build());
        em.flush();
    }

    @AfterEach
    void rollback() {
        em.getTransaction().rollback();
        em.close();
    }

    private static Car car(CarModel model, String vin) {
        return Car.builder().carModel(model).vinNumber(vin).year(2022).status(CarStatus.AVAILABLE)
                .sellingPrice(new BigDecimal("10000")).build();
    }

    private <T extends BaseEntity> T persist(T entity) {
        entity.setCreatedAt(LocalDateTime.now());
        em.persist(entity);
        return entity;
    }

    private static EventRequest.EventRequestBuilder event() {
        return EventRequest.builder().type("MEETING").title("T").startTime(LocalDateTime.now().plusDays(1));
    }

    private static FinancialTransactionRequest.FinancialTransactionRequestBuilder fee() {
        return FinancialTransactionRequest.builder().transactionType(TransactionType.FEE)
                .amount(new BigDecimal("100")).transactionDate(LocalDateTime.now().minusHours(1));
    }

    private Event storedEvent(Long id) {
        em.flush();
        em.clear();
        return em.find(Event.class, id);
    }

    private FinancialTransaction storedRow(Long id) {
        em.flush();
        em.clear();
        return em.find(FinancialTransaction.class, id);
    }

    @Test
    @DisplayName("event with a car")
    void eventWithCar() {
        EventResponse created = events.createEvent(event().carId(car.getId()).build());
        Event stored = storedEvent(created.getId());
        assertThat(stored.getCar().getId()).isEqualTo(car.getId());
        assertThat(stored.getMotorcycle()).isNull();
    }

    @Test
    @DisplayName("event with a motorcycle")
    void eventWithMotorcycle() {
        EventResponse created = events.createEvent(event().motorcycleId(motorcycle.getId()).build());
        Event stored = storedEvent(created.getId());
        assertThat(stored.getMotorcycle().getId()).isEqualTo(motorcycle.getId());
        assertThat(stored.getCar()).isNull();
    }

    @Test
    @DisplayName("event without a vehicle")
    void eventWithoutVehicle() {
        Event stored = storedEvent(events.createEvent(event().build()).getId());
        assertThat(stored.getCar()).isNull();
        assertThat(stored.getMotorcycle()).isNull();
    }

    @Test
    @DisplayName("event update: other fields keep the vehicle, a new vehicle replaces it")
    void eventUpdate() {
        Long id = events.createEvent(event().carId(car.getId()).build()).getId();

        events.updateEvent(id, event().title("Renamed").build());
        Event stored = storedEvent(id);
        assertThat(stored.getTitle()).isEqualTo("Renamed");
        assertThat(stored.getCar().getId()).isEqualTo(car.getId());

        events.updateEvent(id, event().carId(otherCar.getId()).build());
        assertThat(storedEvent(id).getCar().getId()).isEqualTo(otherCar.getId());

        events.updateEvent(id, event().motorcycleId(motorcycle.getId()).build());
        stored = storedEvent(id);
        assertThat(stored.getMotorcycle().getId()).isEqualTo(motorcycle.getId());
        assertThat(stored.getCar()).isNull();
    }

    @Test
    @DisplayName("transaction with a car")
    void transactionWithCar() {
        FinancialTransactionResponse created = transactions.createTransaction(fee().carId(car.getId()).build());
        FinancialTransaction stored = storedRow(created.getId());
        assertThat(stored.getCar().getId()).isEqualTo(car.getId());
        assertThat(stored.getMotorcycle()).isNull();
    }

    @Test
    @DisplayName("transaction with a motorcycle")
    void transactionWithMotorcycle() {
        FinancialTransactionResponse created =
                transactions.createTransaction(fee().motorcycleId(motorcycle.getId()).build());
        FinancialTransaction stored = storedRow(created.getId());
        assertThat(stored.getMotorcycle().getId()).isEqualTo(motorcycle.getId());
        assertThat(stored.getCar()).isNull();
    }

    @Test
    @DisplayName("transaction without a vehicle (rent, salaries)")
    void transactionWithoutVehicle() {
        FinancialTransaction stored = storedRow(transactions.createTransaction(fee().build()).getId());
        assertThat(stored.getCar()).isNull();
        assertThat(stored.getMotorcycle()).isNull();
    }

    @Test
    @DisplayName("transaction update: other fields keep the vehicle, a new vehicle replaces it")
    void transactionUpdate() {
        Long id = transactions.createTransaction(fee().carId(car.getId()).build()).getId();

        transactions.updateTransaction(id, fee().description("Edited").build());
        assertThat(storedRow(id).getCar().getId()).isEqualTo(car.getId());

        transactions.updateTransaction(id, fee().carId(otherCar.getId()).build());
        assertThat(storedRow(id).getCar().getId()).isEqualTo(otherCar.getId());

        transactions.updateTransaction(id, fee().motorcycleId(motorcycle.getId()).build());
        FinancialTransaction stored = storedRow(id);
        assertThat(stored.getMotorcycle().getId()).isEqualTo(motorcycle.getId());
        assertThat(stored.getCar()).isNull();
    }
}
