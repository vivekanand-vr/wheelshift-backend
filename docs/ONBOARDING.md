# Onboarding a new maintainer

A two-week plan for a Java/Spring developer who takes over this backend. Deploying it is covered in
[deployment/HANDOVER.md](deployment/HANDOVER.md). Day-to-day conventions are in [CONTRIBUTING.md](../CONTRIBUTING.md).

## What the system is

WheelShift Pro is the backend for a used-vehicle (cars and motorcycles) dealership: inventory, storage locations,
inspections, clients, inquiries, reservations, sales and the finance ledger, tasks and events, role-based
dashboards, in-app, email and push notifications, and file storage. One Spring Boot 4 / Java 17 application, MySQL,
Redis, Kafka (notifications only), optional AI service. REST API under `/api/v1`, JWT authentication, 20+ controllers.

```
Client ─► Controller ─► Service ─► Repository ─► MySQL
              │            ├──► Redis (cache, locks, rate limits, SSE)
              │            ├──► Kafka ─► consumers ─► Redis pub/sub ─► SSE to browser / email
              │            └──► S3 or local disk (files), AI service (HTTP)
              └─ security: JWT filter ─► permission checks (@PreAuthorize) ─► data scopes
```

## Before day 1 (the person handing over does this)

- Repo, CI and deployment access; a dev `.env`; a SUPER_ADMIN in every environment.
- A 60-minute screen-share walking through [the running app](http://localhost:8080/swagger-ui.html) and one
  vehicle's life: add car, inspect, reserve, sell, see the ledger and the notification.

## Day 1: run it

Prerequisites: Java 17, Maven 3.9+, Docker.

```bash
cp .env.example .env                                  # fill in values
docker compose -f docker-compose-dev.yml up -d mysql redis kafka
mvn spring-boot:run -Dspring-boot.run.profiles=dev    # PowerShell: quote it  "-Dspring-boot.run.profiles=dev"
```

* Health: <http://localhost:8080/actuator/health>. Swagger: <http://localhost:8080/swagger-ui.html>.
* Dev profile enables the demo logins, e.g. `superadmin@wheelshift.com` / `admin123`.
* Seed data: `bash scripts/seed_all.sh`.
* Do **not** start the whole compose file and `mvn spring-boot:run` together: compose also starts the app
  (`ws-pro-dev`) on port 8080. Use one or the other.
* Import the Postman collections ([postman/README.md](../postman/README.md)) and run `01 - Auth`.
* Run the tests: `mvn test`. The integration tests use Testcontainers (Docker must be running); how unit and
  integration tests are split and run is in [CONTRIBUTING §9](../CONTRIBUTING.md).

You are done with day 1 when you can log in, create a car through Swagger and see it in phpMyAdmin
(<http://localhost:8081>).

## Week 1: understand it

| Day | Read | Then do |
|---|---|---|
| 2 | [CONTRIBUTING §1–4](../CONTRIBUTING.md) architecture, layers, domain map | Trace `POST /api/v1/cars` from `CarController` to the table. |
| 3 | [BUSINESS_LOGIC.md](BUSINESS_LOGIC.md) (vehicle, reservation, sale state machines) | Reserve a car, sell it, read the resulting rows and ledger entries. |
| 3 | [DATABASE_DESIGN.md](DATABASE_DESIGN.md) | Open `db/migration/V1`, `V14`/`V15` (merged car/motorcycle tables) and `V42`. |
| 4 | [rbac/README.md](rbac/README.md) and [auth/README.md](auth/README.md) | Log in as different roles and see which endpoints answer 403. Find where a permission is declared and how data scopes filter lists. |
| 5 | [features/notifications/README.md](features/notifications/README.md), [deployment/KAFKA.md](deployment/KAFKA.md) | Trigger a notification, watch it in Kafka UI (<http://localhost:8083>) and in the SSE stream. |
| 5 | [caching/REDIS_CACHING_GUIDE.md](caching/REDIS_CACHING_GUIDE.md), [features/dashboard/README.md](features/dashboard/README.md) | Find what evicts a dashboard cache. |

## Week 2: change it

1. **Fix a small issue** end to end: branch, change, unit test, run the tests, PR.
2. **Add a field** to an entity: new Flyway migration (never edit an old one), entity, DTO, mapper, test.
   Follow [CONTRIBUTING §5–6](../CONTRIBUTING.md).
3. **Add a permission-guarded endpoint** and its Postman request; update [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).
4. **Rehearse a deployment** to a staging environment from [HANDOVER.md](deployment/HANDOVER.md), including the
   bootstrap administrator and a rollback.
5. **Read the risk list** below and agree an order for it with the owner.

## Map of the code

| Package (`com.wheelshiftpro`) | What is there |
|---|---|
| `controller` | REST endpoints (`rbac/`, `notifications/` sub-packages). Thin: validation and delegation. |
| `service`, `service/impl` | Business rules and transactions. `service/dashboard` holds the database aggregates behind the dashboards; `service/storage` the local/S3 backends. |
| `repository` | Spring Data JPA repositories and specifications. |
| `entity`, `enums`, `dto`, `mapper` | Persistence model, API contract, MapStruct mappers. |
| `security` | JWT filter, `EmployeeUserDetails`, permission and data-scope enforcement, token revocation. |
| `config` | Security, CORS, Redis, Kafka (`KafkaConfig`, `KafkaProductionGuard`), mail, ShedLock, startup guards (`JwtSecretGuard`, `FileStorageTypeCheck`), `BootstrapAdminInitializer`. |
| `messaging`, `notification` | Kafka producer/consumers and notification delivery. |
| `scheduler` | Six `@Scheduled` jobs (reminders, overdue tasks, reservation expiry, storage capacity, digest, republish). |
| `exception` | `GlobalExceptionHandler`: every error becomes the same `ErrorResponse` shape with a stable `code`. |
| `client` | HTTP client of the AI service. |
| `src/main/resources/db/migration` | Flyway `V1`–`V47`. |
| `src/test` | Unit tests, `it/` integration tests on real MySQL (Testcontainers), `ArchitectureRulesTest` (layer rules). |

## Things that surprise people

* **Spring Boot 4.** Several auto-configurations moved into starters. The project uses plain `spring-kafka`, so
  Kafka is configured by hand in `KafkaConfig` (including the `KafkaAdmin` bean that creates the topics). The
  `spring.kafka.*` property hints come from `additional-spring-configuration-metadata.json`; add new custom
  properties there or the IDE shows "unknown property".
* **Dev Kafka has auto-create off** on purpose. Topics exist only because the app creates them.
* **Data scopes.** A permission says *what* an employee can do, a data scope says *which rows*. A list endpoint that
  ignores the scope is a bug (see `DataScope*Test`).
* **Vehicle status** changes only through the reservation, sale and move flows; manual changes are limited to
  `AVAILABLE` <-> `MAINTENANCE`.
* **UTC everywhere**; API timestamps end in `Z`.
* **Demo accounts** exist only in the `dev` profile and are disabled outside it by a Flyway callback (`DemoAccountsFlywayCallback`).
* **Migrations are forward-only.** Fix mistakes with a new migration.
* **The `.github/` folder is untracked** and CI has to be re-added (see HANDOVER §6).

## Known gaps and risks (as of this handover)

1. The committed default AI-service key and compose passwords (HANDOVER §6).
2. Prod Kafka is not provisioned: the compose broker is single-node/plaintext and the app refuses it in prod.
3. Multi-tenancy / dealership onboarding is only a proposal: [CLIENT_ONBOARDING_AND_MULTI_TENANCY_PLAN.md](CLIENT_ONBOARDING_AND_MULTI_TENANCY_PLAN.md).
4. The AI service is a separate project; see [AI_SERVICE_OVERVIEW.md](AI_SERVICE_OVERVIEW.md).
5. Spring Boot is on 4.0.3 (a newer 4.0.x patch is available); plan a routine upgrade with the integration tests.
6. Remaining test-code warnings: unchecked generics in Mockito captors and `Specification` mocks.
7. Notification `.DLT` topics have no replay tool or alert yet.
8. Open work and per-operation test coverage: [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).

## Who to ask / where things live

Fill this in during the handover: owner, repository, CI, environments and URLs, cloud account, secrets store,
on-call contact, issue tracker, frontend repository, AI-service repository.
