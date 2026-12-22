package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.InquiryRequest;
import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.InquiryResponse;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.mapper.CarMapper;
import com.wheelshiftpro.mapper.InquiryMapper;
import com.wheelshiftpro.mapper.MotorcycleMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.InquiryRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.security.RbacTestSupport;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.ReservationService;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.utils.PageRequests;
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
import org.mapstruct.factory.Mappers;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Leads, motorcycle search and purchase-price visibility (JPA, real mappers)")
class LeadsAndSearchJpaTest {

    private static LocalContainerEntityManagerFactoryBean factoryBean;
    private static EntityManagerFactory emf;
    private EntityManager em;

    @BeforeAll
    static void boot() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:leads;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE,YEAR,MONTH,DAY", "sa", "");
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

    private MotorcycleRepository motorcycles;
    private InquiryServiceImpl leads;
    private Client client;
    private Employee rep, other;
    private Car car;
    private Motorcycle honda, yamaha;
    private StorageLocation north;

    @BeforeEach
    void seed() {
        em = emf.createEntityManager();
        em.getTransaction().begin();
        JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
        motorcycles = factory.getRepository(MotorcycleRepository.class);
        DataScopeFilter scope = mock(DataScopeFilter.class);
        when(scope.restriction()).thenReturn(java.util.Optional.empty());
        leads = new InquiryServiceImpl(factory.getRepository(InquiryRepository.class),
                Mappers.getMapper(InquiryMapper.class), factory.getRepository(ClientRepository.class),
                factory.getRepository(CarRepository.class), motorcycles, factory.getRepository(EmployeeRepository.class),
                factory.getRepository(SaleRepository.class), mock(AuditService.class), scope,
                mock(ReservationService.class), mock(NotificationEventHelper.class));

        client = persist(Client.builder().name("K").email("k@test").build());
        rep = persist(Employee.builder().name("Rep").email("rep@test").passwordHash("x").build());
        other = persist(Employee.builder().name("Other").email("other@test").passwordHash("x").build());
        north = persist(StorageLocation.builder().name("North").address("1 North St").totalCapacity(10).build());
        CarModel model = persist(CarModel.builder().make("Toyota").model("Corolla").variant("LE").bodyType("SEDAN").build());
        car = persist(Car.builder().carModel(model).vinNumber("CARVIN00000000001").year(2022).color("Red")
                .status(CarStatus.AVAILABLE).sellingPrice(new BigDecimal("10000"))
                .purchasePrice(new BigDecimal("8000")).build());
        honda = motorcycle("Honda", "CB350", "MOTOVIN0000000001", 2021, "5000", north);
        yamaha = motorcycle("Yamaha", "MT-15", "MOTOVIN0000000002", 2024, "7000", null);
        em.flush();
    }

    private Motorcycle motorcycle(String make, String model, String vin, int year, String price, StorageLocation at) {
        MotorcycleModel m = persist(MotorcycleModel.builder().make(make).model(model).year(year).build());
        return persist(Motorcycle.builder().motorcycleModel(m).vinNumber(vin).manufactureYear(year)
                .status(MotorcycleStatus.AVAILABLE).sellingPrice(new BigDecimal(price)).storageLocation(at)
                .purchasePrice(new BigDecimal("4000")).purchaseDate(LocalDate.now()).build());
    }

    private List<Long> ids(Specification<Motorcycle> spec) {
        return motorcycles.findAll(spec, Sort.by("id")).stream().map(Motorcycle::getId).toList();
    }

    private static Specification<Motorcycle> search(String term, String vin, MotorcycleStatus status, Long location,
                                                    String brand, String model, Integer minYear, Integer maxYear,
                                                    String minPrice, String maxPrice) {
        return MotorcycleServiceImpl.searchSpec(term, vin, status, location, brand, model, minYear, maxYear,
                minPrice == null ? null : new BigDecimal(minPrice), maxPrice == null ? null : new BigDecimal(maxPrice));
    }

    @Test
    @DisplayName("motorcycle search: every filter narrows the result; none returns everything")
    void motorcycleSearch() {
        Long h = honda.getId();
        Long y = yamaha.getId();
        assertThat(ids(search(null, null, null, null, null, null, null, null, null, null))).containsExactly(h, y);
        assertThat(ids(search("yama", null, null, null, null, null, null, null, null, null))).containsExactly(y);
        assertThat(ids(search(null, "0001", null, null, null, null, null, null, null, null))).containsExactly(h);
        assertThat(ids(search(null, null, MotorcycleStatus.SOLD, null, null, null, null, null, null, null))).isEmpty();
        assertThat(ids(search(null, null, null, north.getId(), null, null, null, null, null, null))).containsExactly(h);
        assertThat(ids(search(null, null, null, null, "honda", "cb", null, null, null, null))).containsExactly(h);
        assertThat(ids(search(null, null, null, null, null, null, 2022, 2024, null, null))).containsExactly(y);
        assertThat(ids(search(null, null, null, null, null, null, null, null, "4000", "6000"))).containsExactly(h);
    }

    private InquiryRequest.InquiryRequestBuilder lead() {
        return InquiryRequest.builder().clientId(client.getId()).inquiryType("PURCHASE").message("Interested");
    }

    private Inquiry stored(Long id) {
        sync();
        return em.find(Inquiry.class, id);
    }

    @Test
    @DisplayName("a lead keeps its assignee and follow-up date, and a motorcycle lead is a MOTORCYCLE lead")
    void createLead() {
        InquiryResponse created = leads.createInquiry(lead().motorcycleId(honda.getId())
                .assignedEmployeeId(rep.getId()).followUpDate(LocalDate.now().plusDays(2)).build());

        Inquiry stored = stored(created.getId());
        assertThat(stored.getAssignedEmployee().getId()).isEqualTo(rep.getId());
        assertThat(stored.getFollowUpDate()).isEqualTo(LocalDate.now().plusDays(2));
        assertThat(stored.getVehicleType()).isEqualTo(VehicleType.MOTORCYCLE);
        assertThat(created.getVehicle().getType()).isEqualTo(VehicleType.MOTORCYCLE);
        assertThat(created.getVehicle().getMake()).isEqualTo("Honda");
    }

    @Test
    @DisplayName("leads are filtered by assignee and by follow-up date (open ones, late ones included)")
    void searchLeads() {
        Long late = leads.createInquiry(lead().carId(car.getId()).assignedEmployeeId(rep.getId())
                .followUpDate(LocalDate.now().minusDays(1)).build()).getId();
        Long later = leads.createInquiry(lead().carId(car.getId()).assignedEmployeeId(rep.getId())
                .followUpDate(LocalDate.now().plusDays(9)).build()).getId();
        Long others = leads.createInquiry(lead().carId(car.getId()).assignedEmployeeId(other.getId())
                .followUpDate(LocalDate.now()).build()).getId();
        Long closed = leads.createInquiry(lead().carId(car.getId()).assignedEmployeeId(rep.getId())
                .followUpDate(LocalDate.now()).build()).getId();
        em.find(Inquiry.class, closed).setStatus(InquiryStatus.CLOSED);
        sync();

        assertThat(leads.searchInquiries(null, null, rep.getId(), null, null, null, 0, 20).getContent())
                .extracting(InquiryResponse::getId).containsExactlyInAnyOrder(late, later, closed);
        assertThat(leads.searchInquiries(null, null, rep.getId(), LocalDate.now(), null, null, 0, 20).getContent())
                .extracting(InquiryResponse::getId).containsExactly(late);
        assertThat(leads.searchInquiries(null, null, null, LocalDate.now(), null, null, 0, 20).getContent())
                .extracting(InquiryResponse::getId).containsExactlyInAnyOrder(late, others);
    }

    @Test
    @DisplayName("purchase price and margin: administrators only; every other role gets the rest of the vehicle")
    void purchasePrice() {
        CarMapper cars = Mappers.getMapper(CarMapper.class);
        MotorcycleMapper bikes = Mappers.getMapper(MotorcycleMapper.class);
        for (RoleType role : RoleType.values()) {
            RbacTestSupport.authenticate(RbacTestSupport.employee(1L, role));
            boolean admin = role == RoleType.SUPER_ADMIN || role == RoleType.ADMIN;

            CarResponse c = cars.toResponse(car);
            MotorcycleResponse m = bikes.toResponse(honda);

            assertThat(c.getPurchasePrice() != null).as(role + " car").isEqualTo(admin);
            assertThat(m.getPurchasePrice() != null).as(role + " motorcycle").isEqualTo(admin);
            assertThat(m.getProfitMargin() != null).as(role + " margin").isEqualTo(admin);
            assertThat(c.getSellingPrice()).as(role + " selling price").isNotNull();
            assertThat(m.getSellingPrice()).as(role + " selling price").isNotNull();
        }
        RbacTestSupport.clear();
        assertThat(cars.toResponse(car).getPurchasePrice()).isNull();
    }

    @Test
    @DisplayName("only administrators can sort by the purchase price, directly or through a relation")
    void sortByPurchasePrice() {
        RbacTestSupport.authenticate(RbacTestSupport.employee(1L, RoleType.SALES));
        for (String property : List.of("purchasePrice", "car.purchasePrice")) {
            assertThatThrownBy(() -> PageRequests.of(0, 20, Sort.by(property)))
                    .isInstanceOf(ForbiddenException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "PURCHASE_PRICE_RESTRICTED");
        }
        assertThat(PageRequests.of(0, 20, Sort.by("sellingPrice"))).isNotNull();

        RbacTestSupport.authenticate(RbacTestSupport.employee(1L, RoleType.ADMIN));
        assertThat(PageRequests.of(0, 20, Sort.by("purchasePrice"))).isNotNull();
    }
}
