# WheelShift Pro — Backend

> Spring Boot backend for a used-vehicle dealership (cars and motorcycles).
> Covers the full lifecycle of a sale — inventory, inspections, leads, reservations, sales and
> financials — plus tasks, a calendar, real-time notifications, AI recommendations and lead
> scoring, all behind role-based access control.

![System architecture](docs/images/system-architecture.png)

---

## Quick Start

### Option 1 — Full Docker (recommended)

```bash
git clone <repository-url>
cd wheelshift-backend

# Start the API plus MySQL, Redis, Kafka, Kafka UI, phpMyAdmin, Redis Commander
docker-compose -f docker-compose-dev.yml up -d

# Follow application logs
docker-compose -f docker-compose-dev.yml logs -f ws-pro

# Tear down (keeps data) / tear down and wipe data
docker-compose -f docker-compose-dev.yml down
docker-compose -f docker-compose-dev.yml down -v
```

| Service | URL |
|---------|-----|
| API | http://localhost:8080/api/v1 |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/api-docs |
| Actuator / Health | http://localhost:8080/actuator/health |
| phpMyAdmin | http://localhost:8081 |
| Redis Commander | http://localhost:8082 |
| Kafka UI | http://localhost:8083 |
| Redis Insights | http://localhost:5540 |

Seed demo data (cars, motorcycles, clients, sales, inquiries): `bash scripts/seed_all.sh`.

### Option 2 — Local (IDE / terminal)

**Prerequisites:** Java 17, Maven 3.9+, Docker

```bash
# 1. Start infrastructure only
docker-compose -f docker-compose-dev.yml up -d mysql redis kafka

# 2. Load environment variables (IntelliJ: EnvFile plugin → add .env)
export $(cat .env | grep -v '^#' | xargs)

# 3. Run with the dev profile (run this if running in powershell -> mvn spring-boot:run "-Dspring-boot.run.profiles=dev")
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The JVM and the database connection run in **UTC** regardless of the host's time zone; every API timestamp ends in `Z`.

---

## Environment Variables

Secrets come from environment variables. The `.env` file at the project root (gitignored) holds local values:

```bash
# Database
DB_URL=jdbc:mysql://localhost:3307/wheelshift_db?...
DB_USERNAME=wheelshift_user
DB_PASSWORD=your_password

# Redis
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_PASSWORD=

# Kafka — localhost:9092 maps to the broker's EXTERNAL listener when running outside Docker
KAFKA_BOOTSTRAP_SERVERS=localhost:9092

# JWT (generate with: openssl rand -hex 32)
JWT_SECRET=change_this_in_production
JWT_EXPIRATION_MS=86400000

# Signed file URLs — defaults to JWT_SECRET; set to rotate independently
FILE_URL_SIGNING_SECRET=
FILE_URL_TTL_SECONDS=7200

# CORS — comma-separated origins or patterns (e.g. https://*.example.com); never '*'
CORS_ALLOWED_ORIGINS=http://localhost:3000

# File storage: local (dev default) or s3 (prod default). Leave the keys empty to use an IAM role
FILE_STORAGE_TYPE=local
S3_BUCKET_NAME=
AWS_REGION=ap-south-1
AWS_ACCESS_KEY=
AWS_SECRET_KEY=

# Frontend links in emails, and SMTP (empty host = emails are only logged)
APP_FRONTEND_URL=http://localhost:3000
SPRING_MAIL_HOST=
SPRING_MAIL_USERNAME=
SPRING_MAIL_PASSWORD=
NOTIFICATION_EMAIL_FROM=no-reply@wheelshift.local

# Push notifications to the mobile app: Firebase service-account file (empty: pushes are only logged)
FCM_CREDENTIALS_FILE=

# First administrator on a new non-dev installation (remove after the first start)
BOOTSTRAP_ADMIN_EMAIL=
BOOTSTRAP_ADMIN_PASSWORD=

# AI service (similar vehicles + lead scoring)
# Generate key with: python -c "import secrets; print(secrets.token_hex(32))"
AI_SERVICE_BASE_URL=http://localhost:8000
AI_SERVICE_API_KEY=change_this_in_production
AI_SERVICE_ENABLED=true
```

Never hardcode secrets in `application.properties` or any committed file. In production `DB_*`, `REDIS_*`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`, `KAFKA_*` and the first administrator are required; the full list, with defaults, is in [docs/deployment/HANDOVER.md](docs/deployment/HANDOVER.md).

---

## Technology Stack

| Category | Technology |
|----------|------------|
| Framework | Spring Boot 4.0 |
| Language | Java 17 |
| Build | Maven 3.9+, JaCoCo, OWASP dependency-check |
| Database | MySQL 8.0 |
| ORM / Schema | Spring Data JPA (Hibernate) + Flyway (V1–V49) |
| Mapping | MapStruct 1.5.5 + Lombok |
| JSON | Jackson 3 (API) with a UTC `…Z` date-time contract |
| Security | Spring Security 7, JWT (JJWT 0.12), method security on every endpoint |
| Caching | Redis 7 (Spring Cache): dashboards, model catalogues, RBAC reference data |
| Async messaging | Apache Kafka 4.x, KRaft mode (spring-kafka) |
| Real-time push | Server-Sent Events (SSE) via Redis Pub/Sub fan-out |
| Scheduling | `@Scheduled` + ShedLock (Redis distributed lock) |
| AI integration | WheelShift AI service over WebClient (timeout + graceful fallback) |
| Observability | Spring Actuator, Micrometer / Prometheus, `X-Request-Id` correlation |
| API docs | SpringDoc OpenAPI 3 / Swagger UI |
| Testing | JUnit 5, Mockito, MockMvc, ArchUnit, Testcontainers (MySQL 8, Redis), JaCoCo |
| Logging | Logback (console + file; JSON via Logstash encoder in prod) |
| Containers | Docker, Docker Compose |

---

## Features

### Core business
- **Vehicle inventory** — cars and motorcycles: available → reserved → sold, maintenance, location moves with full movement history
- **Inspections** — car and motorcycle inspection records with photos
- **Storage locations** — multi-facility capacity tracking with 80 % / 100 % alerts
- **Clients** — profiles, purchase history, 360° view
- **Leads (inquiries)** — assignment, response workflow, conversion to reservation
- **Reservations** — deposits, cancellation, automatic expiry, conversion to sale
- **Sales** — commission calculation, automatic ledger entry, client and location side effects
- **Financial ledger** — purchases, repairs, deposits, fees, refunds; date-range summaries
- **Tasks** — Kanban board, priorities, overdue detection
- **Calendar** — appointments and test drives with client, attendees, location and notes
- **AI recommendations** — similar vehicles; degrades gracefully when the AI service is down
- **AI lead scoring** — 0–100 score with Hot/Warm/Cold tiers and per-signal breakdown; batch scoring (≤ 50)

![Sales pipeline](docs/images/sales-pipeline.png)

### API contract
- One success envelope (`{success, message, data, timestamp}`) and one error format (`{status, code, detail, errors[]}`) on every endpoint
- Paging with `page`/`size` (≤ 100) and `sort=field,asc|desc` on every list
- JSON request bodies for all action endpoints (`{status}`, `{locationId}`, `{employeeId}`, …)
- `allowedActions` on detail responses so clients render only permitted buttons
- `/meta/enums` and `/meta/file-types` reference data; `/employees/lookup` and `/clients/lookup` pickers
- Signed, expiring file URLs usable directly in `<img>` tags
- Full contract: [docs/FRONTEND_IMPLEMENTATION_PLAN.md](docs/FRONTEND_IMPLEMENTATION_PLAN.md) §3

### Role-based dashboards
Five dashboards — Admin, Sales, Inspector, Finance, Store Manager — and `GET /dashboard/me`, which returns the right one for the signed-in user. Every widget respects the employee's data scopes; dashboards are cached per employee.

### Security & RBAC
- 6 built-in roles: `SUPER_ADMIN`, `ADMIN`, `SALES`, `STORE_MANAGER`, `INSPECTOR`, `FINANCE`
- A fixed catalog of 75 `resource:action` permissions and a role → permission matrix, both in code (`PermissionCode`, `RolePermissions`); custom per-employee grants of catalog permissions
- Escalation guards: nobody changes their own access; SUPER_ADMIN/ADMIN roles and anything of a SUPER_ADMIN only by a SUPER_ADMIN; last SUPER_ADMIN protected
- **Data scopes** enforced in every module, in the query (lists, totals, statistics, dashboards) and on by-id calls: LOCATION by the vehicle's storage location, ASSIGNMENT by owner ("my" inquiries, tasks, sales, events, clients, reservations), DEPARTMENT by the owner's department (include/exclude, fail-closed) — see [docs/rbac/README.md](docs/rbac/README.md) §6; **record ACLs** grant access to a single car, client, inquiry, reservation, sale or transaction
- Endpoint access is decided by permission (`@PreAuthorize("hasAuthority('cars:write')")` on every method, verified by `EndpointAccessMatrixTest`); record ACLs widen it per record and data scopes narrow what each employee sees
- Stateless JWT, plus refresh tokens for the mobile app; login never reveals whether an email exists; self-service password and profile updates
- Audit log for every write (REGULAR / HIGH / CRITICAL)

![Request pipeline](docs/images/request-pipeline.png)

### Notifications
- Channels: in-app, email and push (mobile app, through Firebase); per-employee preferences (opt-out, severity threshold, quiet hours, digest)
- Asynchronous delivery through Kafka (`notification.jobs.inapp` / `.email` / `.push`), manual acknowledgement
- Real-time push over SSE: `GET /api/v1/notifications/stream/me`, authenticated by Bearer header or a one-time ticket (`POST /notifications/stream-ticket`) for native `EventSource`; heartbeat every 25 s
- Typed event catalogue (`NotificationEventType`: `INQUIRY_ASSIGNED`, `TASK_OVERDUE`, `SALE_COMPLETED`, …)

---

## API Reference

**Base URL:** `http://localhost:8080/api/v1` · **Interactive docs:** `/swagger-ui.html` · **Spec:** `/api-docs`

| Group | Base path | Controller |
|-------|-----------|------------|
| Auth | `/auth` | `AuthController` |
| Cars | `/cars` | `CarController` |
| Car models | `/car-models` | `CarModelController` |
| Car inspections | `/car-inspections` | `CarInspectionController` |
| Motorcycles | `/motorcycles` | `MotorcycleController` |
| Motorcycle models | `/motorcycle-models` | `MotorcycleModelController` |
| Motorcycle inspections | `/motorcycle-inspections` | `MotorcycleInspectionController` |
| Storage locations | `/storage-locations` | `StorageLocationController` |
| Clients | `/clients` | `ClientController` |
| Employees | `/employees` | `EmployeeController` |
| Inquiries | `/inquiries` | `InquiryController` |
| Reservations | `/reservations` | `ReservationController` |
| Sales | `/sales` | `SaleController` |
| Financial transactions | `/financial-transactions` | `FinancialTransactionController` |
| Tasks | `/tasks` | `TaskController` |
| Events | `/events` | `EventController` |
| Files | `/files` | `FileStorageController` |
| Dashboards | `/dashboard` | `DashboardController` |
| Notifications | `/notifications` | `NotificationController` |
| Notification preferences | `/notifications/preferences` | `NotificationPreferenceController` |
| Notification templates | `/notifications/templates` | `NotificationTemplateController` |
| Roles (read-only) | `/rbac/roles` | `RoleController` |
| Permission catalog and matrix (read-only) | `/rbac/permissions`, `/rbac/permissions/matrix` | `PermissionController` |
| Employee roles | `/rbac/employees/{id}/roles` | `EmployeeRoleController` |
| Employee permissions | `/rbac/employee-permissions` | `EmployeePermissionController` |
| Data scopes | `/rbac/employees/{id}/scopes` | `DataScopeController` |
| Resource ACLs | `/rbac/acl` | `ResourceACLController` |
| Audit logs | `/audit-logs` | `AuditLogController` |
| AI recommendations | `/recommendations` | `RecommendationController` |
| Lead scoring | `/lead-scoring` | `LeadScoringController` |
| Metadata | `/meta` | `MetaController` |

Every endpoint with its roles and request body: [Frontend plan, Appendix B](docs/FRONTEND_IMPLEMENTATION_PLAN.md#appendix-b--endpoint-index).

**Export the spec** (for frontend type generation): `bash scripts/export-openapi.sh` against a running instance, or `mvn -Popenapi -DskipTests verify` with infrastructure up. Both write `docs/api/openapi.json`.

---

## Database

Schema is managed by **Flyway**; migrations run automatically on startup.

![Core data model](docs/images/erd-core.png)

| Version | Description |
|---------|-------------|
| V1 | Initial schema |
| V2 | Seed data |
| V3 | Column type fixes |
| V4 | RBAC tables |
| V5 | RBAC seed data |
| V6 | Notification tables |
| V7 | Assign employee roles |
| V8 | Fix roles + super admin |
| V9 | Motorcycle tables |
| V10 | Motorcycle movements |
| V11 | Employee custom permissions |
| V12 | File storage tables |
| V13 | File storage columns |
| V14 | Merge car-related tables |
| V15 | Merge motorcycle-related tables |
| V16 | Seed car models from dataset |
| V17 | Seed motorcycle models from dataset |
| V18 | Align notification event types to enum |
| V19 | Storage location triggers |
| V20 | Split vehicle count by type |
| V21 | Add vehicle description |
| V22 | Audit logs table |
| V23 | Notification digest support (compound index) |
| V24 | Financial transaction `car_id` nullable (motorcycle-only entries) |
| V25 | Sale `car_id` nullable (motorcycle sales) |
| V26 | Event client, attendees (`event_attendees`), location, notes |
| V27 | Allow repeat reservations per car (drop unique `uk_reservation_car`) |
| V28 | `employees.token_version` (token revocation) |
| V29 | Reservation status `FULFILLED` (data fix) |
| V30 | Recount storage-location vehicle counts |
| V31 | `notification_jobs.read_at` (read state separate from delivery) |
| V32 | `tasks.created_by_id` + task notification templates |
| V33 | `financial_transactions.sale_id` (ledger row linked to its sale) |
| V34 | Concurrency control: `version` columns, `uk_sale_motorcycle`, one active reservation per vehicle |
| V35 | Scheduler alert tracking (event reminders, location capacity level) |
| V36 | `notification_preferences.time_zone` |
| V37 | `financial_transactions.payment_method` |
| V38 | `car_inspections.inspector_id` |
| V39 | `reservations.expiry_reminder_sent_at` + workflow templates |
| V40 | `password_reset_tokens` (password reset, invitations) |
| V41 | Release vehicles left `RESERVED` by expired reservations (data fix) |
| V42 | `notification_jobs.last_attempt_at` + retry indexes |
| V43 | Ledger rows without a vehicle (overheads) |
| V44 | Release cars reserved by test-drive events (data fix) |
| V45 | `inquiries.follow_up_date` |
| V46 | `refresh_tokens` (mobile sessions) |
| V47 | `push_devices` (push notifications) |
| V48 | `reservations.car_id` nullable (motorcycle reservations) |
| V49 | Movement history is deleted with its car |

Migration files: `src/main/resources/db/migration/`. Manual rollback scripts: `src/main/resources/db/rollbacks/`.

**Never modify a committed migration.** Add a new `V{n+1}__...sql` (and a rollback script — `MigrationRollbackCoverageTest` fails the build without one) for any schema change. `mvn verify` applies every migration to a fresh MySQL 8.

### Running migrations manually

The Flyway Maven plugin reads `DB_USERNAME` / `DB_PASSWORD` from your environment:

```bash
export $(cat .env | grep -v '^#' | xargs)   # Linux/macOS; on Windows use the IDE's EnvFile plugin

mvn flyway:migrate    # apply pending migrations
mvn flyway:info       # current status
mvn flyway:validate   # applied migrations match local scripts
mvn flyway:repair     # repair history after fixing a failed migration

# Different host or database
mvn flyway:migrate -Dflyway.url=jdbc:mysql://other-host:3306/wheelshift_db
```

> Make sure MySQL is up (`docker-compose -f docker-compose-dev.yml up -d mysql`) first.

---

## Testing

```bash
mvn test                                # unit tests only (903 tests, no Docker)
mvn verify                              # unit + integration tests (needs Docker) + coverage
mvn install -DskipTests                 # fast iteration
mvn test -Dtest=ArchitectureRulesTest   # architecture rules only
# coverage: target/site/jacoco (unit) · jacoco-it (integration) · jacoco-merged (both)
```

![Test layers and CI](docs/images/testing-layers.png)

Unit tests use JUnit 5 and Mockito; HTTP-level behaviour uses standalone MockMvc; `ScopeSpecificationsJpaTest` and `DashboardJpaTest` run real queries against an in-memory H2 database. The `*IT` integration tests (`src/test/java/.../it`) start the whole application on Testcontainers MySQL 8 and Redis: all Flyway migrations plus schema validation, parallel sales and location slots, the ledger, paging, scheduler writes and dashboards. Without Docker they are skipped. CI (`.github/workflows/ci.yml`) runs `mvn verify` on every push to `master` and every pull request. `ArchitectureRulesTest` (ArchUnit) enforces the layered architecture on every build — a failure is a build failure; fix the architecture, never skip the test. See [CONTRIBUTING.md](CONTRIBUTING.md#9-testing) for writing an integration test.

### Testing with Postman

`postman/` holds one collection per API module (24 in total, `01-auth` … `24-recommendations`), a shared `wheelshift-local` environment and the fixtures they use. Each collection logs in, creates its own data, runs its scenarios and cleans up, so it can run on its own in Postman or with Newman:

```bash
newman run postman/collections/02-storage-locations.postman_collection.json -e postman/environments/wheelshift-local.postman_environment.json
```

See [postman/README.md](postman/README.md) for import steps and the full Newman loop.

---

## Development Status

| Module | Status |
|--------|--------|
| Core business APIs | ✅ Complete |
| RBAC (roles, permissions, custom permissions, data scopes, ACLs) | ✅ Complete — every endpoint gated by a catalog permission, custom grants enforced, escalation guards, data scopes in every module and dashboard |
| Method security on every endpoint | ✅ Complete |
| Unified API contract (envelope, paging/sorting, JSON actions, allowedActions) | ✅ Complete |
| Notification system (Kafka, delivery rules, SSE with ticket auth) | ✅ Complete |
| Dashboards | ✅ Complete — figures computed by scoped database aggregates |
| Redis caching (dashboards, model catalogues, RBAC reference data) | ✅ Complete — dashboards cleared after every write, catalogues on model writes |
| File storage (local + S3) with signed URLs | ✅ Complete |
| Self-service account (password, profile) | ✅ Complete |
| Audit logging | ✅ Complete |
| AI recommendations & lead scoring | ✅ Complete |
| Database migrations (V49, rollback script for every migration from V27) | ✅ Complete |
| Docker setup | ✅ Complete |
| Observability (Actuator, Prometheus, X-Request-Id) | ✅ Complete |
| Distributed scheduling (ShedLock) | ✅ Complete |
| OpenAPI export | ✅ Script; Maven profile not yet run in CI |
| Unit tests | ✅ 903 passing |
| Postman collections (24 modules, Newman-ready) | ✅ See [postman/README.md](postman/README.md) |
| Integration tests (Testcontainers MySQL + Redis, CI) | ✅ 10 passing (`mvn verify`) |
| End-to-end tests (REST Assured) | 📋 Planned |

Known gaps (ACL grants only widen GET/PUT by id; file downloads not checked against the parent record) are tracked in [docs/IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md#known-gaps).

---

## Documentation

| Doc | Description |
|-----|-------------|
| [docs/deployment/HANDOVER.md](docs/deployment/HANDOVER.md) | Production deployment, environment variables, dependencies, operations, security checklist and handover checklist |
| [docs/ONBOARDING.md](docs/ONBOARDING.md) | Two-week onboarding plan for a new maintainer, code map, known gaps |
| [docs/deployment/KAFKA.md](docs/deployment/KAFKA.md) | Kafka in production (managed service, enforced settings, ACLs) |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Architecture, folder conventions, how to add features and migrations |
| [docs/design/README.md](docs/design/README.md) | Design brief for web and mobile prototypes: roles, flows, screens, field-level data contract, sample data |
| [docs/FRONTEND_IMPLEMENTATION_PLAN.md](docs/FRONTEND_IMPLEMENTATION_PLAN.md) | API contract, module build order and endpoint index for the frontend |
| [docs/BUSINESS_LOGIC.md](docs/BUSINESS_LOGIC.md) | Business rules for every operation, with state machine diagrams |
| [docs/IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md) | Implementation and test coverage tracker, known gaps |
| [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) | Entity-relationship diagrams and schema |
| [docs/PRODUCT_DOCUMENTATION.md](docs/PRODUCT_DOCUMENTATION.md) | Product overview |
| [docs/AI_SERVICE_OVERVIEW.md](docs/AI_SERVICE_OVERVIEW.md) | AI service architecture and roadmap |
| [docs/auth/README.md](docs/auth/README.md) | Authentication, session and error codes |
| [docs/rbac/README.md](docs/rbac/README.md) | RBAC: authorization layers, permission catalog, role matrix, endpoint → permission table, escalation guards, data scopes, admin API, developer checklist |
| [docs/caching/REDIS_CACHING_GUIDE.md](docs/caching/REDIS_CACHING_GUIDE.md) | Redis caching and other Redis uses |
| [docs/file-handling/README.md](docs/file-handling/README.md) | File storage, signed URLs and S3 migration |
| [docs/features/notifications/README.md](docs/features/notifications/README.md) | Notification system and SSE |
| [docs/features/dashboard/README.md](docs/features/dashboard/README.md) | Dashboards |
| [docs/features/tasks/README.md](docs/features/tasks/README.md) | Task management and Kanban board |
| [docs/CLIENT_ONBOARDING_AND_MULTI_TENANCY_PLAN.md](docs/CLIENT_ONBOARDING_AND_MULTI_TENANCY_PLAN.md) | Proposal: onboarding dealerships and multi-tenancy (not built yet) |
| [postman/README.md](postman/README.md) | Postman collections (one per module) and environment; running them with Newman |

Diagrams live in `docs/images/` (PNG). Their Graphviz sources are in `docs/images/src/*.dot`; see [docs/images/README.md](docs/images/README.md) to regenerate them.
