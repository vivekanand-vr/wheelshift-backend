package com.wheelshiftpro.it;

import com.wheelshiftpro.entity.BaseEntity;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Base of the integration tests (issue 033): the whole application on a real MySQL 8 (schema built by the Flyway
 * migrations, then checked by Hibernate's {@code ddl-auto=validate}) and a real Redis, both from Testcontainers.
 * Kafka has no broker and the scheduled jobs are off (see {@code application-test.properties}).
 *
 * <p>The containers are started once per JVM and shared by every {@code *IT} class, so the Spring context is
 * cached across them. The database keeps the V2 seed data and what earlier tests wrote, so tests create their own
 * rows (unique names via {@link #unique}) and assert on those rows or on differences, never on table totals.
 *
 * <p>Run with {@code mvn verify} (Failsafe). Without Docker the tests are skipped, not failed.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
public abstract class IntegrationTestBase {

    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>(DockerImageName.parse("mysql:8.0"))
            .withDatabaseName("wheelshift_db")
            .withUsername("wheelshift")
            .withPassword("wheelshift")
            // V19 creates triggers; with binary logging on, a non-SUPER user needs this to do so
            .withCommand("--log-bin-trust-function-creators=1",
                    "--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci");

    private static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    /** Starts the containers when the first context is built (after JUnit has checked that Docker is there). */
    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        Startables.deepStart(MYSQL, REDIS).join();
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
                + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected TransactionTemplate tx;

    @PersistenceContext
    protected EntityManager em;

    /** A short unique suffix for names, e-mails and VINs. */
    protected static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }

    /** Runs {@code work} in its own committed transaction. */
    protected <T> T committed(Supplier<T> work) {
        return tx.execute(status -> work.get());
    }

    // ── fixtures (call inside committed(...)) ───────────────────────────────────

    protected <T> T persist(T entity) {
        if (entity instanceof BaseEntity base && base.getCreatedAt() == null) {
            base.setCreatedAt(LocalDateTime.now());
        }
        em.persist(entity);
        return entity;
    }

    protected StorageLocation location(int capacity, int cars, int motorcycles) {
        return persist(StorageLocation.builder().name("IT location " + unique()).address("1 Test Street")
                .totalCapacity(capacity).currentCarCount(cars).currentMotorcycleCount(motorcycles).build());
    }

    protected Employee employee() {
        String id = unique();
        return persist(Employee.builder().name("IT employee " + id).email("it-" + id.toLowerCase() + "@test.example")
                .passwordHash("x").build());
    }

    protected Client client() {
        String id = unique();
        return persist(Client.builder().name("IT client " + id).email("client-" + id.toLowerCase() + "@test.example")
                .build());
    }

    protected Car car(StorageLocation location, CarStatus status, String purchasePrice) {
        CarModel model = persist(CarModel.builder().make("ITMake").model("ITModel").variant(unique())
                .bodyType("SEDAN").build());
        return persist(Car.builder().carModel(model).vinNumber(("ITCAR" + unique() + "XX").substring(0, 17))
                .year(2022).status(status).storageLocation(location)
                .purchasePrice(new BigDecimal(purchasePrice)).sellingPrice(new BigDecimal(purchasePrice).add(BigDecimal.TEN))
                .purchaseDate(LocalDate.now().minusDays(30)).build());
    }

    protected Motorcycle motorcycle(StorageLocation location, MotorcycleStatus status, String purchasePrice) {
        MotorcycleModel model = persist(MotorcycleModel.builder().make("ITMake").model("ITBike " + unique())
                .year(2023).build());
        return persist(Motorcycle.builder().motorcycleModel(model).vinNumber(("ITMOTO" + unique() + "XX").substring(0, 17))
                .manufactureYear(2023).status(status).storageLocation(location)
                .purchasePrice(new BigDecimal(purchasePrice)).purchaseDate(LocalDate.now().minusDays(30)).build());
    }
}
