package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.notifications.RegisterPushDeviceRequest;
import com.wheelshiftpro.dto.response.notifications.PushDeviceResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.RefreshToken;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.notifications.PushPlatform;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.RefreshTokenRepository;
import com.wheelshiftpro.repository.notifications.PushDeviceRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.impl.notifications.PushDeviceServiceImpl;
import com.wheelshiftpro.utils.SecretTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@DisplayName("Refresh tokens and push devices (JPA)")
class MobileSessionJpaTest {

    private static LocalContainerEntityManagerFactoryBean factoryBean;
    private static EntityManagerFactory emf;
    private EntityManager em;

    @BeforeAll
    static void boot() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:mobilesession;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE,YEAR,MONTH,DAY", "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setPackagesToScan("com.wheelshiftpro.entity");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.dialect", "org.hibernate.dialect.H2Dialect",
                "hibernate.session_factory.interceptor", new OptionalVehicleJpaTest.CreatedAtInterceptor(),
                "jakarta.persistence.validation.mode", "none"));
        factoryBean.afterPropertiesSet();
        emf = factoryBean.getObject();
    }

    @AfterAll
    static void shutdown() {
        factoryBean.destroy();
    }

    @AfterEach
    void rollback() {
        RbacTestSupport.clear();
        em.getTransaction().rollback();
        em.close();
    }

    private <X> X persist(X entity) {
        em.persist(entity);
        return entity;
    }

    private void sync() {
        em.flush();
        em.clear();
    }

    private RefreshTokenServiceImpl tokens;
    private RefreshTokenRepository repository;
    private PushDeviceServiceImpl devices;
    private Employee asha, ben;

    @BeforeEach
    void seed() {
        em = emf.createEntityManager();
        em.getTransaction().begin();
        JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
        repository = factory.getRepository(RefreshTokenRepository.class);
        tokens = new RefreshTokenServiceImpl(repository, mock(AuditService.class));
        devices = new PushDeviceServiceImpl(factory.getRepository(PushDeviceRepository.class),
                factory.getRepository(EmployeeRepository.class));
        asha = persist(employee("asha@test"));
        ben = persist(employee("ben@test"));
        em.flush();
    }

    private static Employee employee(String email) {
        return Employee.builder().name(email).email(email).passwordHash("x").status(EmployeeStatus.ACTIVE).build();
    }

    private RefreshToken stored(String token) {
        sync();
        return repository.findByTokenHash(SecretTokens.hash(token)).orElseThrow();
    }

    private void assertRefused(String token) {
        assertThatThrownBy(() -> tokens.rotate(token)).isInstanceOf(SessionExpiredException.class);
    }

    @Test
    @DisplayName("a token is stored as a hash only and can be exchanged for the next one, again and again")
    void rotation() {
        String first = tokens.issue(asha).token();
        assertThat(stored(first).getTokenHash()).isNotEqualTo(first).hasSize(64);

        String second = tokens.rotate(first).token();
        String third = tokens.rotate(second).token();

        assertThat(List.of(first, second, third)).doesNotHaveDuplicates();
        assertThat(stored(third).getFamilyId()).isEqualTo(stored(first).getFamilyId());
    }

    @Test
    @DisplayName("a retry shortly after use works; later reuse ends the session of that device, not of others")
    void reuse() {
        String otherDevice = tokens.issue(asha).token();
        String first = tokens.issue(asha).token();
        String second = tokens.rotate(first).token();
        assertThat(tokens.rotate(first).token()).isNotBlank(); // the answer got lost: retried within the grace period

        stored(first).setUsedAt(LocalDateTime.now().minusMinutes(5));
        sync();
        assertRefused(first);
        sync();

        assertRefused(second);
        assertThat(tokens.rotate(otherDevice).token()).isNotBlank();
    }

    @Test
    @DisplayName("unknown, expired and signed-out tokens are refused")
    void refused() {
        assertRefused("made-up");

        String expired = tokens.issue(asha).token();
        stored(expired).setExpiresAt(LocalDateTime.now().minusSeconds(1));
        sync();
        assertRefused(expired);

        String signedOut = tokens.rotate(tokens.issue(ben).token()).token();
        tokens.revoke(signedOut);
        tokens.revoke("made-up");
        sync();
        assertRefused(signedOut);
    }

    @Test
    @DisplayName("a password change, sign-out everywhere or deactivation ends every refresh token")
    void revokedWithTheEmployee() {
        String token = tokens.issue(asha).token();
        sync();
        em.find(Employee.class, asha.getId()).setTokenVersion(1);
        sync();
        assertRefused(token);

        String inactive = tokens.issue(ben).token();
        sync();
        em.find(Employee.class, ben.getId()).setStatus(EmployeeStatus.SUSPENDED);
        sync();
        assertRefused(inactive);
    }

    @Test
    @DisplayName("signing in clears the employee's dead tokens")
    void housekeeping() {
        String expired = tokens.issue(asha).token();
        stored(expired).setExpiresAt(LocalDateTime.now().minusDays(1));
        sync();

        tokens.issue(asha);
        sync();

        assertThat(repository.findByTokenHash(SecretTokens.hash(expired))).isEmpty();
    }

    private static RegisterPushDeviceRequest phone(String token) {
        return RegisterPushDeviceRequest.builder().token(token).platform(PushPlatform.ANDROID).deviceName("Pixel").build();
    }

    @Test
    @DisplayName("registering twice keeps one device; a shared phone belongs to whoever signed in last")
    void deviceMoves() {
        devices.register(asha.getId(), phone("fcm-1"));
        devices.register(asha.getId(), phone("fcm-1"));
        sync();
        assertThat(devices.getDevices(asha.getId())).hasSize(1);

        devices.register(ben.getId(), phone("fcm-1"));
        sync();
        assertThat(devices.getDevices(asha.getId())).isEmpty();
        assertThat(devices.getDevices(ben.getId())).extracting(PushDeviceResponse::getDeviceName).containsExactly("Pixel");
    }

    @Test
    @DisplayName("devices of a revoked session are not reachable until the app registers again")
    void revokedDevice() {
        devices.register(asha.getId(), phone("fcm-1"));
        sync();
        em.find(Employee.class, asha.getId()).setTokenVersion(1);
        sync();
        assertThat(devices.getDevices(asha.getId())).isEmpty();

        devices.register(asha.getId(), phone("fcm-1"));
        sync();
        assertThat(devices.getDevices(asha.getId())).hasSize(1);
    }

    @Test
    @DisplayName("an employee removes only their own devices; sign-out removes by push token")
    void unregister() {
        Long id = devices.register(asha.getId(), phone("fcm-1")).getId();
        sync();
        assertThatThrownBy(() -> devices.unregister(ben.getId(), id)).isInstanceOf(ResourceNotFoundException.class);
        devices.unregister(asha.getId(), id);

        devices.register(asha.getId(), phone("fcm-2"));
        sync();
        devices.unregisterToken("fcm-2");
        sync();
        assertThat(devices.getDevices(asha.getId())).isEmpty();
    }
}
