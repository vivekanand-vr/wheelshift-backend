# Contributing to WheelShift Pro

This guide covers everything you need to contribute to the WheelShift Pro backend:
architecture overview, folder conventions, how to add features, database migrations,
and development workflow.

---

## Table of Contents

1. [Architecture Overview](#1-architecture-overview)
2. [Project Structure](#2-project-structure)
3. [Layered Architecture Rules](#3-layered-architecture-rules)
4. [Domain Map](#4-domain-map)
5. [Adding a New Feature — Step-by-Step](#5-adding-a-new-feature--step-by-step)
6. [Database Migrations](#6-database-migrations)
7. [Security & RBAC](#7-security--rbac)
8. [Running Locally](#8-running-locally)
9. [Testing](#9-testing)
10. [Code Conventions](#10-code-conventions)

---

## 1. Architecture Overview

### Request Lifecycle

![Request pipeline: filter chain, method security and error mapping](docs/images/request-pipeline.png)

```
  HTTP Client
      │
      ▼
┌─────────────────────────────────────────────────────────────────┐
│  Servlet / Spring Security Filter Chain                         │
│                                                                 │
│   RequestCorrelationFilter  ──► injects X-Request-Id into MDC  │
│           │                                                     │
│   SortParameterFilter  ──► ?sort= into SortContextHolder       │
│           │                                                     │
│   JwtAuthenticationFilter  ──► validates Bearer token          │
│           │                    (or one-time SSE ?ticket= on     │
│           │                     /notifications/stream/me only)  │
│           │                                                     │
│   CommonsRequestLoggingFilter ──► logs request (dev only)      │
└───────────────────┬─────────────────────────────────────────────┘
                    │
                    ▼
          ┌─────────────────┐
          │   Controller    │  @RestController  /api/v1/{resource}
          │                 │  @PreAuthorize — permission per method
          │                 │  returns ApiResponse<T> / PageResponse<T>
          └────────┬────────┘
                   │  (any exception ──► GlobalExceptionHandler ──► ErrorResponse)
                   │  DTO (Request)
                   ▼
          ┌─────────────────┐
          │    Service      │  interface  ◄── injected by type
          │   (interface)   │
          └────────┬────────┘
                   │  entity / domain objects
                   ▼
          ┌─────────────────┐
          │  ServiceImpl    │  @Service @Transactional
          │                 │  business logic, validation,
          │                 │  cache management
          └──────┬──────────┘
                 │
        ┌────────┴──────────┐
        │                   │
        ▼                   ▼
┌──────────────┐   ┌────────────────┐
│  Repository  │   │  Other Service │  (cross-service calls allowed)
│ (JPA/Spring) │   │   (interface)  │
└──────┬───────┘   └────────────────┘
       │
       ▼
┌──────────────┐
│    MySQL     │  via HikariCP connection pool
│  (Flyway)    │  schema managed by versioned migration scripts
└──────────────┘

  Async / Scheduled paths:
  ┌─────────────────────────────────────────────┐
  │  scheduler/ReservationExpiryScheduler       │
  │       │                                     │
  │       ├── @SchedulerLock (Redis/ShedLock)   │
  │       └── Repository (direct — schedulers   │
  │           are allowed to use repositories)  │
  └─────────────────────────────────────────────┘

  Caching layer (Redis):
  ┌──────────────────────────────────────────────┐
  │  @Cacheable on ServiceImpl (today: only the  │
  │    5 dashboards in DashboardServiceImpl)     │
  │  CacheInvalidationService for manual evict   │
  │  RedisConfig — named TTL regions             │
  └──────────────────────────────────────────────┘

  Other Redis uses: SSE tickets (sse:ticket:*, 60 s, GETDEL),
  notification Pub/Sub fan-out to SSE (notification:*:*), ShedLock.
  Notifications flow: NotificationJob ──► Kafka ──► consumer ──► Redis Pub/Sub ──► SSE.
```

See [docs/caching/REDIS_CACHING_GUIDE.md](docs/caching/REDIS_CACHING_GUIDE.md) for what is and is not cached.

### Technology Stack

```
┌─────────────────────────────────────────────────────────┐
│               WheelShift Pro — Stack                    │
├─────────────────┬───────────────────────────────────────┤
│ Runtime         │ Java 17, Spring Boot 4.x               │
│ Web             │ Spring MVC (servlet stack)             │
│ Security        │ Spring Security 6, JWT (JJWT 0.12)    │
│ Persistence     │ Spring Data JPA, Hibernate, MySQL 8    │
│ Schema          │ Flyway (versioned migrations)          │
│ Caching         │ Redis 7 (Spring Cache abstraction)     │
│ Messaging       │ Kafka (notifications) + Redis Pub/Sub  │
│ Real-time       │ Server-Sent Events (SSE)               │
│ Mapping         │ MapStruct 1.5 + Lombok                 │
│ Scheduling      │ @Scheduled + ShedLock (Redis lock)     │
│ Observability   │ Spring Actuator, Micrometer/Prometheus │
│ Docs            │ SpringDoc OpenAPI 3 / Swagger UI       │
│ Validation      │ Jakarta Bean Validation (JSR-380)      │
│ Build           │ Maven, JaCoCo, OWASP dependency-check  │
│ Containers      │ Docker, Docker Compose                 │
└─────────────────┴───────────────────────────────────────┘
```

---

## 2. Project Structure

```
wheelshift-backend/
├── Dockerfile
├── docker-compose.yml           ← production compose
├── docker-compose-dev.yml       ← development compose (DB + Redis)
├── .env                         ← local secrets (gitignored — never commit)
├── pom.xml
│
├── src/
│   ├── main/
│   │   ├── java/com/wheelshiftpro/
│   │   │   │
│   │   │   ├── WheelShiftProApplication.java
│   │   │   │
│   │   │   ├── client/              ← outbound HTTP clients (AIServiceClient)
│   │   │   │
│   │   │   ├── config/              ← Spring @Configuration classes
│   │   │   │   ├── AIServiceConfig.java
│   │   │   │   ├── AsyncConfig.java
│   │   │   │   ├── CorsConfig.java          ← cors.allowed-origins
│   │   │   │   ├── HttpLoggingConfig.java
│   │   │   │   ├── JacksonConfig.java       ← Jackson 2 (SSE, security handlers)
│   │   │   │   ├── JpaAuditingConfig.java
│   │   │   │   ├── KafkaConfig.java
│   │   │   │   ├── OpenApiConfig.java
│   │   │   │   ├── RedisConfig.java
│   │   │   │   ├── SecurityConfig.java
│   │   │   │   ├── ShedLockConfig.java
│   │   │   │   ├── SortParameterFilter.java ← ?sort= → SortContextHolder
│   │   │   │   └── UtcDateTimeJacksonConfig.java ← API dates as UTC "…Z"
│   │   │   │
│   │   │   ├── controller/          ← REST controllers (@RestController)
│   │   │   │   ├── ActionParams.java  ← helper: JSON action body vs deprecated query param
│   │   │   │   ├── AuditLogController.java
│   │   │   │   ├── AuthController.java
│   │   │   │   ├── CarController.java
│   │   │   │   ├── CarInspectionController.java
│   │   │   │   ├── CarModelController.java
│   │   │   │   ├── ClientController.java
│   │   │   │   ├── DashboardController.java
│   │   │   │   ├── EmployeeController.java
│   │   │   │   ├── EventController.java
│   │   │   │   ├── FileStorageController.java
│   │   │   │   ├── FinancialTransactionController.java
│   │   │   │   ├── InquiryController.java
│   │   │   │   ├── LeadScoringController.java
│   │   │   │   ├── MetaController.java        ← /meta/enums, /meta/file-types
│   │   │   │   ├── MotorcycleController.java
│   │   │   │   ├── MotorcycleInspectionController.java
│   │   │   │   ├── MotorcycleModelController.java
│   │   │   │   ├── RecommendationController.java
│   │   │   │   ├── ReservationController.java
│   │   │   │   ├── SaleController.java
│   │   │   │   ├── StorageLocationController.java
│   │   │   │   ├── TaskController.java
│   │   │   │   ├── notifications/
│   │   │   │   │   ├── NotificationController.java
│   │   │   │   │   ├── NotificationPreferenceController.java
│   │   │   │   │   └── NotificationTemplateController.java
│   │   │   │   └── rbac/
│   │   │   │       ├── DataScopeController.java
│   │   │   │       ├── EmployeePermissionController.java
│   │   │   │       ├── EmployeeRoleController.java
│   │   │   │       ├── PermissionController.java
│   │   │   │       ├── ResourceACLController.java
│   │   │   │       └── RoleController.java
│   │   │   │
│   │   │   ├── dto/
│   │   │   │   ├── request/         ← inbound payloads (validated)
│   │   │   │   │   ├── action/      ← action-endpoint bodies (status, move, assign, …)
│   │   │   │   │   ├── notifications/
│   │   │   │   │   └── rbac/
│   │   │   │   └── response/        ← outbound payloads (never expose entities)
│   │   │   │       ├── ApiResponse.java   ← envelope for every JSON endpoint
│   │   │   │       ├── PageResponse.java  ← envelope payload for every list
│   │   │   │       ├── dashboard/
│   │   │   │       ├── meta/
│   │   │   │       ├── notifications/
│   │   │   │       └── rbac/
│   │   │   │
│   │   │   ├── entity/              ← @Entity JPA classes (extend BaseEntity)
│   │   │   │   ├── BaseEntity.java  ← createdAt / updatedAt via JPA auditing
│   │   │   │   ├── notifications/
│   │   │   │   └── rbac/
│   │   │   │
│   │   │   ├── enums/               ← all Java enums
│   │   │   │   ├── notifications/
│   │   │   │   └── rbac/
│   │   │   │
│   │   │   ├── exception/           ← custom exceptions + GlobalExceptionHandler
│   │   │   │
│   │   │   ├── mapper/              ← MapStruct interfaces (never write impl)
│   │   │   │   └── rbac/
│   │   │   │
│   │   │   ├── messaging/           ← Kafka producer/consumer for notification jobs
│   │   │   │
│   │   │   ├── notification/        ← Redis Pub/Sub listener + SSE emitter manager
│   │   │   │
│   │   │   ├── repository/          ← Spring Data JPA interfaces only
│   │   │   │   ├── notifications/
│   │   │   │   └── rbac/
│   │   │   │
│   │   │   ├── scheduler/           ← @Scheduled jobs (always use @SchedulerLock)
│   │   │   │
│   │   │   ├── security/            ← JWT, UserDetails, filters, CurrentEmployee helper
│   │   │   │
│   │   │   ├── service/             ← interfaces only (one per domain)
│   │   │   │   ├── impl/            ← @Service implementations
│   │   │   │   │   ├── notifications/
│   │   │   │   │   └── rbac/
│   │   │   │   ├── notifications/
│   │   │   │   └── rbac/
│   │   │   │
│   │   │   ├── utils/               ← stateless helpers (PageRequests, SortContextHolder,
│   │   │   │                           FileUrlSigner, FileUrlBuilder)
│   │   │   └── validation/          ← custom @Constraint annotations + validators
│   │   │
│   │   └── resources/
│   │       ├── application.properties          ← shared base (no secrets)
│   │       ├── application-dev.properties      ← dev overrides
│   │       ├── application-prod.properties     ← prod overrides (all env vars)
│   │       ├── logback-spring.xml              ← logging config
│   │       ├── db/
│   │       │   ├── migration/   ← V{n}__{Description}.sql  (Flyway-managed; latest V42)
│   │       │   └── rollbacks/   ← rollback_V{n}.sql        (manual, documented)
│   │       ├── META-INF/
│   │       │   └── additional-spring-configuration-metadata.json
│   │       └── templates/error/   ← Thymeleaf error pages
│   │
│   └── test/
│       ├── java/com/wheelshiftpro/
│       │   ├── ArchitectureRulesTest.java   ← ArchUnit layer rules (run on every build)
│       │   ├── it/                          ← *IT integration tests (Testcontainers MySQL + Redis)
│       │   └── config/ controller/ db/ messaging/ scheduler/ security/ service/ utils/   ← unit/slice tests
│       └── resources/
│           └── application-test.properties  ← test profile (integration tests)
│
├── scripts/
│   └── export-openapi.sh        ← writes docs/api/openapi.json
│
└── docs/                        ← architecture and feature documentation
    └── images/                  ← diagrams (*.png, rendered with Graphviz)
```

---

## 3. Layered Architecture Rules

These rules are **enforced automatically** by `ArchitectureRulesTest` on every `mvn install`.
A violation is a **build failure** — fix the code, never suppress the test.

```
┌──────────────────────────────────────────────────────────┐
│                      ALLOWED DEPENDENCIES                │
│                                                          │
│  Controller ──► Service (interface only)                 │
│  Controller ──► DTO                                      │
│  Controller ──► Exception                                │
│                                                          │
│  Service ──► Repository                                  │
│  Service ──► Entity                                      │
│  Service ──► DTO                                         │
│  Service ──► another Service (interface only)            │
│                                                          │
│  Mapper ──► Entity                                       │
│  Mapper ──► DTO                                          │
│                                                          │
│  Scheduler ──► Repository  (schedulers are exempt from   │
│  Scheduler ──► Service      the controller→service rule) │
│                                                          │
├──────────────────────────────────────────────────────────┤
│                      FORBIDDEN                           │
│                                                          │
│  Controller ──✗── Repository  (NEVER bypass the service) │
│  Controller ──✗── Entity      (always map to DTO first)  │
│  Service    ──✗── Controller                             │
│  Service    ──✗── jakarta.servlet.*                      │
└──────────────────────────────────────────────────────────┘
```

**Naming conventions (also enforced):**
- All `@RestController` classes → must end with `Controller`
- All classes in `service/impl` → must end with `Impl`

---

## 4. Domain Map

```
┌─────────────────────────────────────────────────────────────────────┐
│                         DOMAIN OVERVIEW                             │
│                                                                     │
│  ┌──────────┐   inspected by   ┌──────────────┐                    │
│  │   Car    │──────────────────│CarInspection │                    │
│  │          │   has model      └──────────────┘                    │
│  │          │──────────────────┌──────────────┐                    │
│  │          │   stored at      │   CarModel   │                    │
│  └──────────┘──────────────────└──────────────┘                    │
│       │  sold via                                                   │
│       │           ┌──────────┐  handled by  ┌──────────┐           │
│       └──────────►│   Sale   │─────────────►│ Employee │           │
│                   └──────────┘              └──────────┘           │
│  ┌────────────┐       │ bought by                │                 │
│  │Motorcycle  │       ▼                          │ assigned to     │
│  │ (mirrors   │   ┌──────────┐                   ▼                 │
│  │  Car dom.) │   │  Client  │              ┌──────────┐           │
│  └────────────┘   └──────────┘              │   Task   │           │
│                                             └──────────┘           │
│  ┌─────────────────┐   ┌──────────────────┐  ┌────────────────┐   │
│  │ StorageLocation │   │   Reservation    │  │    Inquiry     │   │
│  └─────────────────┘   └──────────────────┘  └────────────────┘   │
│                                                                     │
│  ┌─────────────────────────────────────────────────────────────┐   │
│  │  RBAC subsystem                                             │   │
│  │  Employee ──► Role ──► Permission (fixed in code)           │   │
│  │  ResourceACL  EmployeePermission  EmployeeDataScope         │   │
│  └─────────────────────────────────────────────────────────────┘   │
│                                                                     │
│  ┌─────────────────────────────────────────────────────────────┐   │
│  │  Notifications subsystem                                    │   │
│  │  NotificationTemplate ──► NotificationJob                   │   │
│  │  NotificationEvent ──► NotificationDelivery                 │   │
│  │  NotificationPreference (per-employee channel settings)     │   │
│  └─────────────────────────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────────────────────┘
```

### API Endpoint Map

```
/api/v1/
├── auth/                    AuthController
│   ├── POST /login
│   ├── GET  /me
│   ├── PUT  /me/password
│   ├── PUT  /me/profile
│   ├── GET  /validate-session
│   └── POST /logout
│
├── cars/                    CarController
├── car-models/              CarModelController
├── car-inspections/         CarInspectionController
├── motorcycles/             MotorcycleController
├── motorcycle-models/       MotorcycleModelController
├── motorcycle-inspections/  MotorcycleInspectionController
├── clients/                 ClientController
├── employees/               EmployeeController
├── sales/                   SaleController
├── reservations/            ReservationController
├── financial-transactions/  FinancialTransactionController
├── storage-locations/       StorageLocationController
├── tasks/                   TaskController
├── events/                  EventController
├── inquiries/               InquiryController
├── files/                   FileStorageController  (GET /files/public/{id}?exp&sig is public)
├── meta/                    MetaController         (/enums, /file-types)
├── audit-logs/              AuditLogController
├── lead-scoring/            LeadScoringController
├── recommendations/         RecommendationController
│
├── dashboard/               DashboardController
│   ├── GET /me              (role auto-detected)
│   ├── GET /admin
│   ├── GET /sales
│   ├── GET /inspector
│   ├── GET /finance
│   └── GET /store-manager
│
├── notifications/
│   ├── NotificationController           /api/v1/notifications
│   ├── NotificationPreferenceController /api/v1/notifications/preferences
│   └── NotificationTemplateController   /api/v1/notifications/templates
│
└── rbac/
    ├── RoleController               /api/v1/rbac/roles
    ├── PermissionController         /api/v1/rbac/permissions
    ├── EmployeeRoleController       /api/v1/rbac/employees/{id}/roles
    ├── EmployeePermissionController /api/v1/rbac/employee-permissions
    ├── ResourceACLController        /api/v1/rbac/acl
    └── DataScopeController          /api/v1/rbac/employees/{employeeId}/scopes
                                     /api/v1/rbac/employees/scopes/{scopeId}
```

OpenAPI JSON is served at `/api-docs` (Swagger UI at `/swagger-ui.html`); export a snapshot with `scripts/export-openapi.sh` or `mvn -Popenapi -DskipTests verify` → `docs/api/openapi.json`.

---

## 5. Adding a New Feature — Step-by-Step

The checklist below uses a hypothetical **`ServiceRecord`** feature as the running example.

### Step 1 — Database Migration

Create the next versioned script in `src/main/resources/db/migration/`:

```sql
-- File: V43__Add_Service_Records_Table.sql   (latest existing migration is V42)
CREATE TABLE service_records (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    car_id         BIGINT       NOT NULL,
    serviced_by    BIGINT       NOT NULL,
    service_date   DATE         NOT NULL,
    description    TEXT,
    cost           DECIMAL(12,2),
    created_at     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     DATETIME(6)           DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_sr_car      FOREIGN KEY (car_id)       REFERENCES cars(id),
    CONSTRAINT fk_sr_employee FOREIGN KEY (serviced_by)  REFERENCES employees(id)
);
```

Rules:
- File name: `V{next_number}__{Description_In_Title_Case}.sql` (double underscore)
- **Never modify** an existing migration — create a new one instead
- Always include `created_at` / `updated_at` columns if the entity will extend `BaseEntity`
- Add a matching rollback in `db/rollbacks/rollback_V43.sql`
- `DATETIME` columns hold **UTC** (JVM TZ and `hibernate.jdbc.time_zone` are pinned to UTC)

### Step 2 — Entity

```
src/main/java/com/wheelshiftpro/entity/ServiceRecord.java
```

```java
@Entity
@Table(name = "service_records")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ServiceRecord extends BaseEntity {      // ← always extend BaseEntity

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "car_id", nullable = false)
    private Car car;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "serviced_by", nullable = false)
    private Employee servicedBy;

    @NotNull
    @Column(name = "service_date", nullable = false)
    private LocalDate serviceDate;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(precision = 12, scale = 2)
    private BigDecimal cost;
}
```

Rules:
- **Always** extend `BaseEntity` — provides `createdAt`/`updatedAt` via JPA auditing
- Use `FetchType.LAZY` on all `@ManyToOne` / `@OneToMany` by default — avoids N+1
- Never put business logic in entities; use service layer

### Step 3 — Enum (if needed)

```
src/main/java/com/wheelshiftpro/enums/ServiceType.java
```

Place general enums in `enums/`, domain-specific sub-system enums in `enums/notifications/` or `enums/rbac/`.

### Step 4 — Repository

```
src/main/java/com/wheelshiftpro/repository/ServiceRecordRepository.java
```

```java
public interface ServiceRecordRepository extends JpaRepository<ServiceRecord, Long> {

    Page<ServiceRecord> findByCarId(Long carId, Pageable pageable);

    @Query("SELECT s FROM ServiceRecord s WHERE s.car.id = :carId ORDER BY s.serviceDate DESC")
    List<ServiceRecord> findLatestByCarId(@Param("carId") Long carId, Pageable pageable);
}
```

Rules:
- Extend `JpaRepository<Entity, ID>` — that's it, no `@Repository` annotation needed
- Prefer `@Query` JPQL over native SQL unless performance requires it
- Return `Page<T>` for list endpoints, `Optional<T>` for single lookups

### Step 5 — DTOs

**Request:** `src/main/java/com/wheelshiftpro/dto/request/ServiceRecordRequest.java`

```java
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ServiceRecordRequest {

    @NotNull(message = "Car ID is required")
    private Long carId;

    @NotNull(message = "Service date is required")
    private LocalDate serviceDate;

    @Size(max = 2000)
    private String description;

    @DecimalMin(value = "0.0", inclusive = false)
    private BigDecimal cost;
}
```

**Response:** `src/main/java/com/wheelshiftpro/dto/response/ServiceRecordResponse.java`

```java
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ServiceRecordResponse {
    private Long id;
    private Long carId;
    private String carRegistration;
    private LocalDate serviceDate;
    private String description;
    private BigDecimal cost;
    private LocalDateTime createdAt;
}
```

Rules:
- Keep requests and responses in separate classes — they often diverge over time
- Never return entity classes directly from controllers
- Sub-system DTOs go in their respective sub-package (e.g., `dto/request/notifications/`)
- Action endpoints (status change, move, assign, …) take a **JSON request DTO** from `dto/request/action/` (`StatusUpdateRequest<S>`, `MoveVehicleRequest`, `AssignEmployeeRequest`, `DepositStatusRequest`, `ConvertToSaleRequest`, `ConvertInquiryToReservationRequest`) — reuse these, or add a new one there; do not add new query-param-only actions
- `LocalDateTime` fields are **UTC** and serialized as ISO-8601 with `Z` (`2026-12-04T10:15:30Z`, via `UtcDateTimeJacksonConfig`); never convert to local time on the server
- Statistics/aggregate endpoints return a typed response DTO, never `ApiResponse<Object>` or a raw `Map`

### Step 6 — Mapper

```
src/main/java/com/wheelshiftpro/mapper/ServiceRecordMapper.java
```

```java
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface ServiceRecordMapper {

    @Mapping(source = "car.id", target = "carId")
    @Mapping(source = "car.registrationNumber", target = "carRegistration")
    ServiceRecordResponse toResponse(ServiceRecord entity);

    List<ServiceRecordResponse> toResponseList(List<ServiceRecord> entities);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "car", ignore = true)    // set in service after lookup
    @Mapping(target = "servicedBy", ignore = true)
    ServiceRecord toEntity(ServiceRecordRequest request);
}
```

Rules:
- Never write implementation classes — MapStruct generates them at compile time
- Use `@Mapping(target = "...", ignore = true)` for fields set by the service (IDs, relations)
- `componentModel = "spring"` is mandatory — it makes the mapper a Spring bean

### Step 7 — Service Interface

```
src/main/java/com/wheelshiftpro/service/ServiceRecordService.java
```

```java
public interface ServiceRecordService {
    ServiceRecordResponse createServiceRecord(ServiceRecordRequest request);
    ServiceRecordResponse getServiceRecordById(Long id);
    PageResponse<ServiceRecordResponse> getServiceRecordsByCarId(Long carId, int page, int size);
    ServiceRecordResponse updateServiceRecord(Long id, ServiceRecordRequest request);
    void updateStatus(Long id, ServiceRecordStatus status);
    void deleteServiceRecord(Long id);
}
```

### Step 8 — Service Implementation

```
src/main/java/com/wheelshiftpro/service/impl/ServiceRecordServiceImpl.java
```

```java
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class ServiceRecordServiceImpl implements ServiceRecordService {

    private final ServiceRecordRepository repository;
    private final CarRepository carRepository;
    private final EmployeeRepository employeeRepository;
    private final ServiceRecordMapper mapper;

    @Override
    public ServiceRecordResponse createServiceRecord(ServiceRecordRequest request) {
        Car car = carRepository.findById(request.getCarId())
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", request.getCarId()));

        ServiceRecord record = mapper.toEntity(request);
        record.setCar(car);
        ServiceRecord saved = repository.save(record);

        log.info("Created service record id={} for car id={}", saved.getId(), car.getId());
        return mapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public ServiceRecordResponse getServiceRecordById(Long id) {
        return mapper.toResponse(repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRecord", "id", id)));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ServiceRecordResponse> getServiceRecordsByCarId(Long carId, int page, int size) {
        // PageRequests applies the client's ?sort=…, caps size at 100, else uses the default sort
        Pageable pageable = PageRequests.of(page, size, Sort.by("serviceDate").descending());
        return PageResponse.from(repository.findByCarId(carId, pageable).map(mapper::toResponse));
    }

    // ... remaining methods
}
```

Rules:
- Paginated (client-facing) methods **must** build their `Pageable` with `utils/PageRequests.of(page, size, defaultSort)` — never `PageRequest.of(...)` directly. This is what makes the global `sort=field,asc|desc` parameter work (`SortParameterFilter` → `SortContextHolder`), enforces the 100-row cap and maps unknown fields to 400 `INVALID_SORT_FIELD`. (`PageRequest.of(0, n)` is only acceptable for internal fixed "top N" queries that are not exposed as a pageable list.)
- List results are returned as `PageResponse<T>` (`PageResponse.from(page)`), never Spring's `Page<T>`
- Use `security/CurrentEmployee` (`get()`, `require()`, `requireId()`, `hasAuthority(code)`, `assertSelfOr(permission, ...)`) to obtain the current user — don't parse the JWT or pass the caller's id from the client
- Class name **must** end with `Impl` (enforced by ArchUnit)
- Use `@Transactional(readOnly = true)` on read methods — improves DB performance
- Always log creates/updates at `INFO`, reads at `DEBUG`
- Throw typed exceptions from `exception/` (`ResourceNotFoundException`, `BusinessException`, etc.)

### Step 9 — Controller

```
src/main/java/com/wheelshiftpro/controller/ServiceRecordController.java
```

```java
@RestController
@RequestMapping("/api/v1/service-records")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Service Records", description = "Vehicle service history management")
public class ServiceRecordController {

    private final ServiceRecordService serviceRecordService;  // ← inject interface, not impl

    @PostMapping
    @PreAuthorize("hasAuthority('" + Perm.SERVICE_RECORDS_WRITE + "')")   // new catalog permission, see §7
    @Operation(summary = "Create service record")
    public ResponseEntity<ApiResponse<ServiceRecordResponse>> create(
            @Valid @RequestBody ServiceRecordRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Service record created successfully",
                        serviceRecordService.createServiceRecord(request)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.SERVICE_RECORDS_READ + "')")
    @Operation(summary = "Get service record by ID")
    public ResponseEntity<ApiResponse<ServiceRecordResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(serviceRecordService.getServiceRecordById(id)));
    }

    @GetMapping("/car/{carId}")
    @PreAuthorize("hasAuthority('" + Perm.SERVICE_RECORDS_READ + "')")
    @Operation(summary = "Get all service records for a car")
    public ResponseEntity<ApiResponse<PageResponse<ServiceRecordResponse>>> getByCarId(
            @PathVariable Long carId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {   // ?sort= is picked up automatically
        return ResponseEntity.ok(ApiResponse.success(
                serviceRecordService.getServiceRecordsByCarId(carId, page, size)));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('" + Perm.SERVICE_RECORDS_WRITE + "')")
    @Operation(summary = "Change service record status")
    public ResponseEntity<ApiResponse<Void>> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody StatusUpdateRequest<ServiceRecordStatus> body) {  // {"status": "…"}
        serviceRecordService.updateStatus(id, body.getStatus());
        return ResponseEntity.ok(ApiResponse.<Void>success("Status updated successfully", null));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.SERVICE_RECORDS_DELETE + "')")
    @Operation(summary = "Delete service record")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        serviceRecordService.deleteServiceRecord(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Service record deleted successfully", null));
    }
}
```

Rules:
- Class name **must** end with `Controller` (enforced by ArchUnit)
- Always inject the **interface**, never the `Impl` class
- Use `@Valid` on all `@RequestBody` parameters
- **Every endpoint needs `@PreAuthorize` with a catalog permission** (`hasAuthority('" + Perm.X + "')`; never `hasRole`/`hasAnyRole`; `isAuthenticated()` only for self-service endpoints on the caller's own data) — see [§7](#7-security--rbac). `EndpointAccessMatrixTest` fails the build otherwise
- **Every JSON endpoint returns `ApiResponse<T>`** (`{success, message, data, timestamp}`); list endpoints return `ApiResponse<PageResponse<T>>`
- Status codes: 201 for create, 200 for read/update/actions, and **200 with `ApiResponse<Void>` for deletes** — never 204 No Content
- Action endpoints take a JSON body DTO from `dto/request/action/` (existing legacy query params are kept only for backward compatibility via `ActionParams`)
- Errors are not wrapped in `ApiResponse` — throw an exception and let `GlobalExceptionHandler` render `ErrorResponse`
- Add `@Tag` and `@Operation` for Swagger documentation

### Full Checklist Summary

```
New feature checklist:
  [ ] V{n}__Description.sql    in db/migration/
  [ ] rollback_V{n}.sql        in db/rollbacks/
  [ ] {Domain}Entity.java      in entity/          (extends BaseEntity)
  [ ] {Domain}Enum.java        in enums/            (if needed)
  [ ] {Domain}Repository.java  in repository/
  [ ] {Domain}Request.java     in dto/request/
  [ ] {Domain}Response.java    in dto/response/
  [ ] {Domain}Mapper.java      in mapper/
  [ ] {Domain}Service.java     in service/          (interface)
  [ ] {Domain}ServiceImpl.java in service/impl/     (ends with Impl)
  [ ] {Domain}Controller.java  in controller/       (ends with Controller)
  [ ] @PreAuthorize on every endpoint; ApiResponse<T> / PageResponse<T> responses
  [ ] Paginated services use PageRequests.of(page, size, defaultSort)
  [ ] Docs updated; new diagrams as docs/images/*.png
```

---

## 6. Database Migrations

### Naming Convention

```
V{version}__{TitleCase_Description}.sql
└─┬──────┘└──┬────────────────────┘
  │          └── Words separated by single underscore, Title Case
  └── Sequential integer, never reuse or skip
```

Examples:
```
V1__Initial_Schema.sql
V4__Add_RBAC_Tables.sql
V42__Notification_Delivery_Retries.sql               ← latest
V43__Add_Service_Records_Table.sql                    ← next one
```

### Rules

1. **Never modify** a committed migration. Flyway checksums every file — a change causes startup failure.
2. Create a **new migration** for any schema change (add a column → new `ALTER TABLE` script).
3. Migrations run **automatically** on application startup in all environments.
4. Write a matching `db/rollbacks/rollback_V{n}.sql` for every new migration. `MigrationRollbackCoverageTest` fails the build when a migration from V27 on (or V20/V23) has none. Its header documents the pre-checks and the final `DELETE FROM flyway_schema_history WHERE version = '{n}';` step.
5. `mvn verify` applies every migration to a fresh MySQL 8 (Testcontainers, `MigrationsIT`) and validates the schema against the entities; also try them on your Docker Compose database. MySQL-specific rules (generated columns over cascading foreign keys, trigger privileges, …) are only caught there, not by the H2 tests.
6. Store timestamps as UTC — no timezone conversion in SQL defaults or triggers.

The latest migration is **`V42__Notification_Delivery_Retries.sql`** (notification `last_attempt_at` + retry indexes).

### Seed Data

Place initial reference/seed data in a dedicated migration:
```
V2__Seed_Data.sql        ← existing roles, permissions, default configs
V5__Seed_RBAC_Data.sql   ← RBAC seed data
```

Keep DDL (schema) and DML (seed) in separate files — easier to review and roll back.

### Column Naming

| Java field | DB column |
|------------|-----------|
| `registrationNumber` | `registration_number` |
| `createdAt` | `created_at` |
| `fuelType` (enum) | `fuel_type VARCHAR(20)` |
| Boolean | `TINYINT(1)` or `BIT(1)` |
| Money | `DECIMAL(12, 2)` |
| Text > 255 chars | `TEXT` |

---

## 7. Security & RBAC

### Available Roles

```java
// RoleType enum
SUPER_ADMIN    // full system access
ADMIN          // store administration
SALES          // sales operations
STORE_MANAGER  // inventory / storage management
INSPECTOR      // vehicle inspection
FINANCE        // financial reporting
```

### Permissions, not roles

Endpoints are gated by **permissions** (`resource:action`). The catalog (`enums/rbac/PermissionCode` + `security/Perm` constants) and the role → permission matrix (`security/RolePermissions`) live in code; an employee's authorities are `ROLE_<role>`, their roles' permissions and their custom grants. Full model, catalog, matrix and endpoint table: [docs/rbac/README.md](docs/rbac/README.md).

```java
// The usual gate — a compile-time constant, so a typo does not compile
@PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "')")

// With a per-record ACL alternative (GET/PUT /{id} of the six ACL resource types)
@PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "') or @recordAccess.canWrite('CAR', #id)")

// Self-service on the caller's own data only (list it in EndpointAccessMatrixTest.SELF_SERVICE)
@PreAuthorize("isAuthenticated()")
```

Adding a permission (e.g. for the service-records tutorial above):
1. Add `SERVICE_RECORDS_READ/WRITE/DELETE` constants to `Perm` and entries (group + description) to `PermissionCode`.
2. Give them to the right roles in `RolePermissions` (SUPER_ADMIN gets every permission automatically).
3. Use them in `@PreAuthorize`; add the new endpoints to `ADDED` in `EndpointAccessMatrixTest` with the roles you expect.
4. Mirror the permission in `AllowedActionsServiceImpl` if the UI shows a button for it.
5. No migration: `RbacCatalogSyncServiceImpl` writes new permissions and role mappings to the database at start-up.
6. Regenerate the RBAC README tables: `python scripts/rbac_doc_tables.py catalog|matrix|endpoints`.

Roles and permissions cannot be created through the API. RBAC administration (roles, custom grants, scopes, ACLs) is guarded by `RbacAdministrationGuard` — no self-modification, SUPER_ADMIN-only for SUPER_ADMIN/ADMIN roles and SUPER_ADMIN targets.

### Authentication Errors (401)

`JwtAuthenticationFilter` records why a token was rejected and `CustomAuthenticationEntryPoint` writes it as the 401 `code`: `TOKEN_EXPIRED` (expired), `INVALID_TOKEN` (malformed, forged or wrong signature) or `AUTHENTICATION_REQUIRED` (no token). `SESSION_EXPIRED` is only for `/auth/me*` and `CurrentEmployee.requireId()`.

### Data Scopes and Record ACLs

Permissions are not the only gate; employee data scopes and per-record ACLs are enforced in the service layer and controllers:

- **Every business service** applies `DataScopeFilter` (`service/rbac`). Call `restriction()` to get the employee's `ScopeContext` (empty = unrestricted; resolved once per request) and combine the `utils/ScopeSpecifications` builders that fit the module (`vehicles`, `storageLocations`, `vehicleLocation`, `owner`, `attendee`, `clients`, `clientRelation`, `employeeDirectory`) with AND. Guard by-id reads, updates, deletes and creates on a vehicle with `check(scope -> ..., ResourceType, id)`, using `ScopeContext.allowsVehicle/allowsOwner/allowsLocation` or an `exists(spec)` query. A denial throws `ForbiddenException("This record is outside your data scope", "DATA_SCOPE_DENIED")` (403), unless an ACL grants READ on the record. `SUPER_ADMIN` and calls without an authenticated employee (schedulers) are never restricted. The module-by-module rules are in [docs/rbac/README.md](docs/rbac/README.md) §6; add a row there for any new module.
- **Paginated lists, counts and totals** for scoped resources: build the `Pageable` with `PageRequests` and, when the caller is restricted, query with the scope `Specification` so paging, counts, sums and dashboard widgets stay correct (unrestricted callers keep the original repository queries). Do not scope uniqueness checks such as `existsByVin`.
- **Controllers** that must honour a per-record ACL exception OR the `recordAccess` bean onto the permission check for `GET /{id}` / `PUT /{id}`; delete is never ACL-granted:

```java
@PreAuthorize("hasAuthority('" + Perm.INQUIRIES_WRITE + "') or @recordAccess.canWrite('INQUIRY', #id)")
```

`@recordAccess.canRead(type, id)` and `canWrite(type, id)` take a `ResourceType` name (CAR, CLIENT, INQUIRY, RESERVATION, SALE, TRANSACTION). Motorcycles and tasks are not ACL resource types.

Statistics, totals and dashboards are data-scoped too: if you add an aggregate endpoint or dashboard widget, build it from the same scoped specification as the module's list. Test new specifications in `ScopeSpecificationsJpaTest` (runs them against an in-memory H2 database) and the guards in `DataScopeEverywhereTest`.

### Public Endpoints

Add public endpoints to the `SecurityConfig` permit list:

```java
// In SecurityConfig.java — requestMatchers section
.requestMatchers("/api/v1/auth/**").permitAll()
.requestMatchers("/api/v1/your-new-public-path/**").permitAll()
```

Keep this list minimal — e.g. file downloads are public only through signed URLs (`/files/public/{id}?exp&sig`), not by opening `/files/**`. CORS origins come from `cors.allowed-origins` (`CORS_ALLOWED_ORIGINS`; `*` is rejected).

### Current Employee

The JWT (HS256, 24 h; the mobile app renews it with a refresh token) carries the **employee id** as its subject; `JwtAuthenticationFilter` resolves it to an `EmployeeUserDetails` principal. Don't read the token or `Authentication.getName()` yourself — use `security/CurrentEmployee`:

```java
Long me = CurrentEmployee.requireId();               // 401 SESSION_EXPIRED if anonymous
boolean admin = CurrentEmployee.hasAuthority(Perm.NOTIFICATIONS_ADMIN); // permission check in code
CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, true, employeeId); // 403 unless self or holder
```

"Me" endpoints (e.g. `/auth/me`, `/notifications/me`, `/dashboard/me`) take the user from `CurrentEmployee`, never from a path/query id.

---

## 8. Running Locally

### Prerequisites

- Java 17
- Docker + Docker Compose
- Maven 3.9+ (or use `./mvnw`)

### Environment Variables

Copy the `.env` file (already created, gitignored) — it contains all dev defaults:

```bash
# View the variables (they already have dev defaults)
cat .env
```

### Start Infrastructure

```bash
# Start MySQL 8 and Redis 7 in the background
docker-compose -f docker-compose-dev.yml up -d
```

### Start the Application

**IntelliJ IDEA:**
1. Install the *EnvFile* plugin
2. Edit Run Configuration → *EnvFile* tab → enable → add `.env`
3. Run `WheelShiftProApplication`

**VS Code:**
The Spring Boot Dashboard picks up `.env` automatically when the extension is configured.

**Terminal:**
```bash
# Export .env vars then run
export $(cat .env | grep -v '^#' | xargs)
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

### Verify

- API: http://localhost:8080/api/v1/auth/validate-session
- Swagger UI: http://localhost:8080/swagger-ui.html
- Actuator: http://localhost:8080/actuator/health

---

## 9. Testing

### Running Tests

```bash
# Unit tests only (no Docker needed): Mockito, MockMvc slices, H2 JPA tests, ArchUnit rules
mvn test

# Unit + integration tests (*IT, Testcontainers MySQL 8 + Redis; needs Docker) + coverage reports
mvn verify

# A single class
mvn test -Dtest=ArchitectureRulesTest
mvn verify -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=SalesAndLedgerIT   # one IT, no unit tests

# Coverage: target/site/jacoco (unit), target/site/jacoco-it (integration), target/site/jacoco-merged (both)
open target/site/jacoco-merged/index.html
```

CI (`.github/workflows/ci.yml`) runs `mvn verify` on every push to `master` and every pull request.

![Test layers and CI](docs/images/testing-layers.png)

### Test Style

- **Unit tests** (`*Test`, Surefire): `@ExtendWith(MockitoExtension.class)` for services, schedulers, consumers, utils and security helpers; `MockMvcBuilders.standaloneSetup(...)` for controller slices (e.g. `CarControllerActionsTest`). When you add a paginated service method, add/extend a test that exercises `PageRequests` (see `PageRequestsTest`); when you touch date handling, see `UtcDateTimeJsonTest`.
- **H2 JPA tests** (`ScopeSpecificationsJpaTest`, `DashboardJpaTest`): real repositories and Criteria queries on an in-memory H2 database (schema generated from the entities) — fast, but not MySQL and no Flyway.
- **Integration tests** (`*IT` in `src/test/java/com/wheelshiftpro/it`, Failsafe): the whole application on real MySQL 8 and Redis. Use them for anything H2 cannot show: migrations, MySQL SQL and constraints, transactions and concurrency, scheduler writes.

### Writing an Integration Test

Extend `IntegrationTestBase`. It starts the MySQL and Redis containers once per JVM, so every `*IT` class shares one Spring context; without Docker the tests are skipped.

```java
class ServiceRecordIT extends IntegrationTestBase {

    @Autowired ServiceRecordService service;

    @Test
    void recordsAreSavedForTheCar() {
        Car car = committed(() -> car(location(10, 1, 0), CarStatus.AVAILABLE, "8000"));

        service.create(/* … */);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM service_records WHERE car_id = ?",
                Long.class, car.getId())).isEqualTo(1);
    }
}
```

- The database keeps the V2 seed data and the rows of earlier tests, and nothing is rolled back: create your own rows (`unique()` names, the fixture helpers of `IntegrationTestBase` inside `committed(...)`) and assert on those rows or on differences, never on table totals.
- Scheduled jobs are off (`wheelshift.scheduling.enabled=false`): call the job's method yourself. Jobs guarded by ShedLock run at most once per `lockAtLeastFor` window.
- Kafka has no broker: notification sends fail within a second and the jobs end up `FAILED`, as in an outage.
- Without a signed-in user the data scope is unrestricted, so services can be called directly.

### Test Profile

`src/test/resources/application-test.properties` (`@ActiveProfiles("test")`, used by the integration tests) turns caching off (`spring.cache.type=none`), runs Flyway with `ddl-auto=validate`, keeps Kafka off a broker (no topic creation, listeners not started) and switches off the scheduled jobs. It is not packaged into the application jar.

### Architecture Rules (ArchUnit)

`ArchitectureRulesTest` runs on every build and enforces:
- Controllers never access Repositories directly
- Services never depend on Controllers
- Services never import `jakarta.servlet.*`
- All `@RestController` classes end with `Controller`
- All classes in `service/impl` end with `Impl`

**A failing ArchUnit test = build failure. Fix the architecture, do not skip the test.**

---

## 10. Code Conventions

### General

| Rule | Detail |
|------|--------|
| Use Lombok | `@Getter @Setter @Builder @RequiredArgsConstructor @Slf4j` |
| No `System.out.println` | Use `log.info/debug/warn/error` |
| No `@Autowired` fields | Use constructor injection (Lombok `@RequiredArgsConstructor`) |
| Validate at the boundary | `@Valid` on controller request bodies, nothing deeper |
| Secrets → env vars | Never hardcode passwords, keys, or tokens in any file |
| Response envelope | Every JSON endpoint returns `ApiResponse<T>`; lists return `PageResponse<T>`; deletes return 200 + `ApiResponse<Void>` |
| Pagination | Build `Pageable`s with `PageRequests.of(page, size, defaultSort)` — never `PageRequest.of` for client-facing lists |
| Authorization | `@PreAuthorize` on every endpoint; current user via `CurrentEmployee` |
| Action endpoints | JSON body DTOs in `dto/request/action/`, not query params |
| Dates | `LocalDateTime` is UTC and serialized with `Z`; `LocalDate` stays `yyyy-MM-dd` |
| File URLs | Expose files only through signed URLs built by `FileUrlBuilder`/`FileUrlSigner` |

### Logging Levels

```
log.error  ← unexpected exceptions, data integrity issues
log.warn   ← business rule violations, auth failures, retries
log.info   ← creates, updates, deletes, scheduled job starts
log.debug  ← reads, cache hits/misses, detailed flow (dev only)
log.trace  ← SQL, HTTP payloads (never in prod)
```

### Exception Handling

Throw from `exception/` package — `GlobalExceptionHandler` maps these to an `ErrorResponse` (`{type,title,status,detail,instance,code,timestamp,errors[]}`; not wrapped in `ApiResponse`):

| Exception | HTTP Status |
|-----------|-------------|
| `ResourceNotFoundException` | 404 Not Found |
| `DuplicateResourceException` | 409 Conflict |
| `BusinessException` | 409 Conflict (with the exception's `code`) |
| `MethodArgumentNotValidException` (`@Valid` body) | 422 Unprocessable Entity (with `errors[]`) |
| `HttpMessageNotReadableException` (bad JSON / enum / date) | 400 `MALFORMED_REQUEST` |
| `PropertyReferenceException` (unknown sort field) | 400 `INVALID_SORT_FIELD` |
| `InsufficientPermissionException` / `AccessDeniedException` | 403 Forbidden |
| `ForbiddenException(message, code)` | 403 Forbidden (with the exception's `code`, e.g. `DATA_SCOPE_DENIED`, `NOT_NOTIFICATION_RECIPIENT`) |
| `AccountInactiveException` | 403 `ACCOUNT_INACTIVE` |
| `InvalidFileSignatureException` | 403 `INVALID_FILE_SIGNATURE` |
| `SessionExpiredException` | 401 Unauthorized (`SESSION_EXPIRED`) |
| `IllegalArgumentException` | 400 Bad Request |
| `IllegalStateException` | 409 Conflict |
| `FileStorageException` / anything else | 500 Internal Server Error |

### Caching

Use Spring Cache annotations on `ServiceImpl` methods (never on controllers). Today only the five dashboard methods in `DashboardServiceImpl` are `@Cacheable` (including `/dashboard/me`, which goes through the Spring proxy); the other regions in `RedisConfig` are configured but not yet wired. Dashboards are evicted automatically by `config/DashboardCacheEvictionAspect` after any successful `create*`/`update*`/`delete*`/`move*`/`assign*`/`cancel*`/`convert*`/`expire*`/`mark*`/`increment*`/`add*`/`remove*` method of a `service.impl.*ServiceImpl` (or `service.impl.notifications.*ServiceImpl` / `service.impl.rbac.*ServiceImpl`) class, so name write methods accordingly. If you wire another region, add the matching eviction in the same change:

```java
@Cacheable(value = "carModels", key = "#id")
public CarModelResponse getCarModelById(Long id) { ... }

@CacheEvict(value = "carModels", key = "#id")
public CarModelResponse updateCarModel(Long id, CarModelRequest request) { ... }
```

Cache regions and TTLs are configured in `RedisConfig.java`. Keep cache TTLs ≤ 1 h for payloads containing signed file URLs (URLs are valid ≥ 2 h). Remember that calling a `@Cacheable` method from the same class bypasses the cache. See [docs/caching/REDIS_CACHING_GUIDE.md](docs/caching/REDIS_CACHING_GUIDE.md).

### Documentation & Diagrams

- Feature/architecture docs live under `docs/`; update them in the same PR as the behaviour change.
- Diagrams are **PNG files in `docs/images/`**, rendered with Graphviz, and referenced from Markdown with relative paths (e.g. `![Request pipeline](docs/images/request-pipeline.png)` from the repo root, `../images/…` from `docs/<area>/`).
- Regenerate `docs/api/openapi.json` with `scripts/export-openapi.sh` when the API contract changes.

### Adding a Scheduled Job

```java
@Component
@RequiredArgsConstructor
@Slf4j
public class MyScheduledJob {

    @Scheduled(fixedDelayString = "${my.job.interval-ms:60000}")
    @SchedulerLock(name = "MyScheduledJob", lockAtMostFor = "9m", lockAtLeastFor = "30s")
    @Transactional
    public void run() {
        log.info("MyScheduledJob started");
        // ...
    }
}
```

- Place in `scheduler/` package
- Always add `@SchedulerLock` — prevents duplicate execution in multi-node deployments
- `lockAtMostFor` should be less than your `fixedDelay` to prevent lock starvation

### Sub-system Packages

Features that span multiple layers (controller + service + entity + dto) and belong to a bounded sub-system get their own sub-package at each layer:

```
controller/notifications/
service/notifications/          ← interfaces
service/impl/notifications/     ← implementations
entity/notifications/
dto/request/notifications/
dto/response/notifications/
repository/notifications/
enums/notifications/
```

Follow the same pattern for any new bounded sub-system (e.g., `controller/reports/`).
