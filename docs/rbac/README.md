# Role-Based Access Control (RBAC)

**Last updated:** December 22, 2026 · **Applies to:** `master` (Flyway V1–V49; RBAC catalog synchronised at start-up)

This is the single reference for access control in WheelShift: the five layers a request passes, the permission catalog and the role → permission matrix (both defined in code), which permission every endpoint checks, custom per-employee grants, record ACLs, data scopes, the rules for who may change whose access, the administration API, and the checklist for adding endpoints and permissions.

---

## Contents

1. [The short version](#1-the-short-version)
2. [How a request is authorized](#2-how-a-request-is-authorized)
3. [Building blocks](#3-building-blocks)
4. [Roles, the permission catalog and the matrix](#4-roles-the-permission-catalog-and-the-matrix)
5. [Endpoint → permission](#5-endpoint--permission)
6. [Data scopes by module](#6-data-scopes-by-module)
7. [Administration rules: guards and validation](#7-administration-rules-guards-and-validation)
8. [Administration API](#8-administration-api)
9. [Helper services and methods](#9-helper-services-and-methods)
10. [Securing new code (developer checklist)](#10-securing-new-code-developer-checklist)
11. [Database, start-up sync and data model](#11-database-start-up-sync-and-data-model)
12. [Known limitations](#12-known-limitations)
13. [Code map](#13-code-map)

---

## 1. The short version

| # | Layer | Decides | Where |
|---|-------|---------|-------|
| 1 | **Authentication** | who you are | `JwtAuthenticationFilter` (JWT) → `EmployeeUserDetails` |
| 2 | **Permission gate** | may you call this endpoint at all | `@PreAuthorize("hasAuthority('cars:write')")` on **every** controller method (a few self-service endpoints are `isAuthenticated()`) |
| 3 | **Record ACL** | may you read/update *this one record* although your permissions do not allow it | `… or @recordAccess.canRead/canWrite('CAR', #id)` on `GET`/`PUT /{id}` of cars, clients, inquiries, reservations, sales, transactions |
| 4 | **Ownership** | is it yours | notifications and preferences: self or `notifications:admin`; own profile/password via `/auth/me` |
| 5 | **Data scope** | which records you see | `DataScopeFilter` in every business service — LOCATION, ASSIGNMENT, DEPARTMENT (Section 6) |

- **Permissions are what endpoints check.** An employee's permissions are the union of their roles' permissions (the code matrix `RolePermissions`) and their **custom grants**. Granting `inquiries:read` to an INSPECTOR really opens `GET /inquiries` for them.
- **Roles and permissions are fixed in code.** `RoleType` (six roles), `PermissionCode` (the catalog of 75 permissions) and `RolePermissions` (the matrix). There is no API to create, edit or delete roles or permissions, or to change which permissions a role carries. The database tables mirror the code (Section 11).
- **SUPER_ADMIN** holds every permission, passes every ACL check and is never limited by data scopes.
- **Who may change whose access** is enforced by `RbacAdministrationGuard`: nobody changes their own access; only a SUPER_ADMIN touches SUPER_ADMIN/ADMIN roles or a SUPER_ADMIN's roles, grants, scopes, ACLs or account; non-SUPER_ADMIN granters may grant only permissions they hold and never `rbac:*`; the last SUPER_ADMIN keeps the role (Section 7).
- The frontend reads the same picture from `GET /auth/me` (`roles`, effective `permissions`, `dataScopes`) and from `allowedActions` on detail responses, which is computed from the same permissions. That is UI gating only; the server always re-checks.

---

## 2. How a request is authorized

![RBAC authorization flow](../images/rbac-authorization.png)

1. **Authenticate.** `JwtAuthenticationFilter` validates `Authorization: Bearer <jwt>`, loads the employee by the ID in the token and builds `EmployeeUserDetails`. Its authorities are, for each role the employee holds, `ROLE_<ROLE>` plus the role's permissions from `RolePermissions`, plus the employee's custom grants that are in the catalog (anything else stored in `employee_permissions` is ignored). Authorities are rebuilt on **every request**, so role and grant changes apply immediately without a new login. (The SSE stream `GET /notifications/stream/me` may instead use a one-time `?ticket=`.) No token → **401 `AUTHENTICATION_REQUIRED`**; expired → **`TOKEN_EXPIRED`**; malformed or wrongly signed → **`INVALID_TOKEN`**.
2. **URL rules.** `SecurityConfig` makes `/auth/**`, Swagger, `/actuator/health` and signed `GET /files/public/**` public, and requires *some* `rbac:*` permission for anything under `/api/v1/rbac/**` (defence in depth). Everything else just needs authentication at this stage.
3. **Permission gate.** `@PreAuthorize` on the controller method checks the endpoint's permission (`hasAuthority('…')`), optionally OR-ed with a record ACL grant (`@recordAccess`). Failure → **403 `ACCESS_DENIED`**.
4. **Ownership.** Personal endpoints derive the employee from the token or call `CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, …)`; non-owners get 403 (`NOT_NOTIFICATION_RECIPIENT` for someone else's notification).
5. **Data scope.** The service asks `DataScopeFilter.restriction()` for the employee's restriction (resolved once per HTTP request). Lists, searches, counts and totals run as restricted queries; by-id reads, updates, deletes and creates are checked against the record. Outside the scope → **403 `DATA_SCOPE_DENIED`**, unless a record ACL grants READ (Section 6).
6. **Business rules** in the service (409/403/422 with a specific `code`), including the RBAC administration guards of Section 7.

---

## 3. Building blocks

| Concept | What it is | Values / format | Defined in |
|---------|-----------|-----------------|------------|
| **Role** | One of six job roles; an employee can hold several | `SUPER_ADMIN`, `ADMIN`, `SALES`, `INSPECTOR`, `FINANCE`, `STORE_MANAGER` | `enums/rbac/RoleType` (code) |
| **Permission** | A capability `resource:action`, checked by endpoints | 75 codes such as `cars:write`, `rbac:roles:assign` (Section 4) | `enums/rbac/PermissionCode` + `security/Perm` constants (code) |
| **Role → permission matrix** | Which permissions each role carries | SUPER_ADMIN = all | `security/RolePermissions` (code) |
| **Custom grant** | A catalog permission given to one employee, with a reason and the granter | adds to the role permissions in the *effective* set | `employee_permissions` (data) |
| **Record ACL** | Per-record grant to an employee or a role | `resourceType` `CAR` · `CLIENT` · `INQUIRY` · `RESERVATION` · `SALE` · `TRANSACTION`; `subjectType` `EMPLOYEE` · `ROLE` + `subjectId`; `access` `READ` · `WRITE` · `ADMIN` | `resource_acl` (data) |
| **Data scope** | Restriction of which records an employee sees | `scopeType` `LOCATION` (storage-location id) · `DEPARTMENT` (department name) · `ASSIGNMENT` (`OWN`); `effect` `INCLUDE` · `EXCLUDE` | `employee_data_scopes` (data) |

**Effective permissions** = permissions of all the employee's roles (matrix) ∪ their catalog custom grants. This is exactly what `hasAuthority(...)` sees, what `GET /auth/me` returns in `permissions`, what `GET /rbac/permissions/employee/{id}` lists, and what `allowedActions` is computed from.

**How scopes and ACLs behave**

| Rule | Detail |
|------|--------|
| No scope = unrestricted | For each scope type, an employee with no INCLUDE entries is not limited by it |
| INCLUDE limits, EXCLUDE removes | INCLUDE values restrict to those; EXCLUDE values are always hidden, and win over INCLUDE |
| LOCATION values | Storage-location IDs. Validated on write (must exist). A vehicle without a location is hidden when any INCLUDE exists, but visible under EXCLUDE-only scopes. Unparseable INCLUDE values (legacy rows) fail closed |
| ASSIGNMENT | Value `OWN` (validated). Limits owned records (inquiries, tasks, sales, events) to the employee's own, and clients and reservations to "my clients" (Section 6) |
| DEPARTMENT values | Department names (trimmed on write), compared case-insensitively with `Employee.department` (free text). EXCLUDE wins; a record with no owner, or an owner without a department, passes only when there are no INCLUDE entries |
| Combining | All restrictions that apply to a module are combined with AND (e.g. a sale must pass LOCATION **and** ASSIGNMENT **and** DEPARTMENT) |
| ACL grant widens the gate | A grant lets an employee whose permissions do not allow `GET`/`PUT /{id}` read (READ) or update (WRITE, ADMIN) that one record |
| ACL grant overrides a scope | A READ (or higher) grant on a record also lets that employee see it outside their data scope |
| ACL levels | `READ < WRITE < ADMIN`; a higher grant satisfies lower requirements. Delete is never ACL-granted |
| Not ACL resources | Motorcycles and tasks are not ACL resource types |

---

## 4. Roles, the permission catalog and the matrix

![RBAC model](../images/rbac-model.png)

### 4.1 Permission catalog (75 permissions)

Naming: `resource:action`, resource plural and kebab-case (`vehicle-models`, `audit-logs`); RBAC administration permissions are `rbac:<area>:<action>`. Listed by `GET /api/v1/rbac/permissions` (with database ids) in this order.

| Permission | Group | Description |
|---|---|---|
| `cars:read` | Vehicles | View cars, their movement history and similar-car recommendations |
| `cars:write` | Vehicles | Create and update cars, move them between locations, change their status |
| `cars:delete` | Vehicles | Delete cars |
| `motorcycles:read` | Vehicles | View motorcycles, their movement history and similar-motorcycle recommendations |
| `motorcycles:write` | Vehicles | Create and update motorcycles, move them, change their status, VIN/registration checks |
| `motorcycles:delete` | Vehicles | Delete motorcycles |
| `inventory:statistics` | Vehicles | Car inventory statistics, motorcycle counts by status and average selling price |
| `inventory:value` | Vehicles | Vehicle purchase price and profit, total inventory value of cars and motorcycles |
| `vehicle-models:read` | Vehicles | View car and motorcycle models (makes, variants, fuel/body types) |
| `vehicle-models:write` | Vehicles | Create and update car and motorcycle models |
| `vehicle-models:delete` | Vehicles | Delete car and motorcycle models |
| `storage:read` | Storage | View storage locations, their vehicles and capacity |
| `storage:create` | Storage | Create storage locations |
| `storage:update` | Storage | Update storage locations |
| `storage:delete` | Storage | Delete storage locations |
| `inspections:read` | Inspections | View car and motorcycle inspections |
| `inspections:create` | Inspections | Record car and motorcycle inspections |
| `inspections:update` | Inspections | Update inspections |
| `inspections:delete` | Inspections | Delete inspections |
| `clients:read` | Clients | View, search and look up clients, top buyers |
| `clients:write` | Clients | Create and update clients, change client status |
| `clients:delete` | Clients | Delete clients |
| `clients:statistics` | Clients | Client statistics |
| `inquiries:read` | Inquiries | View and search inquiries, inquiry statistics |
| `inquiries:write` | Inquiries | Create and update inquiries, change inquiry status |
| `inquiries:assign` | Inquiries | Assign inquiries to employees |
| `inquiries:convert` | Inquiries | Convert inquiries into reservations |
| `inquiries:delete` | Inquiries | Delete inquiries |
| `lead-scoring:read` | Inquiries | Score inquiries (AI lead scoring) |
| `reservations:read` | Reservations | View reservations |
| `reservations:write` | Reservations | Create, update and cancel reservations |
| `reservations:convert` | Reservations | Convert reservations into sales |
| `reservations:deposit` | Reservations | Mark reservation deposits paid or unpaid |
| `sales:read` | Sales | View sales and sales performance |
| `sales:create` | Sales | Record sales |
| `sales:update` | Sales | Update sales |
| `sales:delete` | Sales | Delete sales (with their ledger row) |
| `sales:totals` | Sales | Total revenue and commission |
| `transactions:read` | Finance | View and search financial transactions, totals and the financial summary |
| `transactions:create` | Finance | Record financial transactions |
| `transactions:update` | Finance | Update financial transactions |
| `transactions:delete` | Finance | Delete financial transactions |
| `employees:lookup` | Employees | Look up colleagues (picker) and open an employee profile |
| `employees:read` | Employees | List and search the employee directory, employees by role, performance |
| `employees:write` | Employees | Create and update employees, change employee status |
| `employees:delete` | Employees | Delete employees |
| `tasks:read` | Tasks & events | View tasks and the task board |
| `tasks:write` | Tasks & events | Create and update tasks, change task status |
| `tasks:assign` | Tasks & events | Assign tasks to employees |
| `tasks:delete` | Tasks & events | Delete tasks |
| `tasks:statistics` | Tasks & events | Task statistics |
| `events:read` | Tasks & events | View calendar events |
| `events:write` | Tasks & events | Create and update events |
| `events:delete` | Tasks & events | Delete events |
| `files:read` | Files | Download files and read file metadata |
| `files:upload` | Files | Upload files |
| `files:archive` | Files | Archive and restore files |
| `files:delete` | Files | Soft- and hard-delete files |
| `files:admin` | Files | Storage statistics and clean-up of deleted files |
| `dashboards:admin` | Dashboards | Admin dashboard |
| `dashboards:sales` | Dashboards | Sales dashboard |
| `dashboards:inspector` | Dashboards | Inspector dashboard |
| `dashboards:finance` | Dashboards | Finance dashboard |
| `dashboards:store-manager` | Dashboards | Store manager dashboard |
| `notifications:admin` | Notifications & audit | Send notification events and jobs, read anyone's notifications and preferences |
| `notification-templates:read` | Notifications & audit | View notification templates |
| `notification-templates:write` | Notifications & audit | Create and update notification templates |
| `notification-templates:delete` | Notifications & audit | Delete notification templates |
| `audit-logs:read` | Notifications & audit | Read the audit log |
| `rbac:read` | RBAC administration | View roles, the permission catalog and matrix, employees' roles, custom permissions, data scopes and ACLs |
| `rbac:roles:assign` | RBAC administration | Assign and remove roles (SUPER_ADMIN and ADMIN roles: SUPER_ADMIN only) |
| `rbac:scopes:manage` | RBAC administration | Add, change and remove employee data scopes |
| `rbac:acl:manage` | RBAC administration | Add and remove record-level ACL grants |
| `rbac:acl:purge` | RBAC administration | Remove every ACL grant of a record at once |
| `rbac:permissions:grant` | RBAC administration | Grant and revoke custom (per-employee) permissions |

### 4.2 Role × permission matrix

SA = SUPER_ADMIN, AD = ADMIN, SL = SALES, IN = INSPECTOR, FI = FINANCE, SM = STORE_MANAGER. Returned by `GET /api/v1/rbac/permissions/matrix`.

The matrix was derived from the role lists the endpoints had when they were gated with `hasAnyRole(...)`, so **every role kept exactly the endpoint access it had** (one deliberate change since: `STORE_MANAGER` may read reservations, because it holds and hands over the vehicles); `EndpointAccessMatrixTest` proves it against the recorded baseline (`src/test/resources/rbac/endpoint-roles-baseline.csv`). `inventory:value` also decides who sees a purchase price: without it, `purchasePrice` and `profitMargin` are left out of every vehicle and dashboard response, and sorting by purchase price is refused (`PurchasePriceAccess`). Granting it as a custom permission shows the prices to that employee. Notable consequences: ADMIN does **not** hold `transactions:update`, `transactions:delete`, `sales:delete`, `notification-templates:delete`, `rbac:acl:purge` or `rbac:permissions:grant`; those are SUPER_ADMIN-only (and FINANCE for `transactions:update`).

| Permission | SA | AD | SL | IN | FI | SM |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| `cars:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `cars:write` | ✓ | ✓ |  |  |  | ✓ |
| `cars:delete` | ✓ | ✓ |  |  |  |  |
| `motorcycles:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `motorcycles:write` | ✓ | ✓ |  |  |  | ✓ |
| `motorcycles:delete` | ✓ | ✓ |  |  |  |  |
| `inventory:statistics` | ✓ | ✓ |  |  |  | ✓ |
| `inventory:value` | ✓ | ✓ |  |  |  |  |
| `vehicle-models:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `vehicle-models:write` | ✓ | ✓ |  |  |  |  |
| `vehicle-models:delete` | ✓ | ✓ |  |  |  |  |
| `storage:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `storage:create` | ✓ | ✓ |  |  |  |  |
| `storage:update` | ✓ | ✓ |  |  |  | ✓ |
| `storage:delete` | ✓ | ✓ |  |  |  |  |
| `inspections:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `inspections:create` | ✓ | ✓ |  | ✓ |  | ✓ |
| `inspections:update` | ✓ | ✓ |  | ✓ |  |  |
| `inspections:delete` | ✓ | ✓ |  |  |  |  |
| `clients:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `clients:write` | ✓ | ✓ | ✓ |  |  |  |
| `clients:delete` | ✓ | ✓ |  |  |  |  |
| `clients:statistics` | ✓ | ✓ |  |  |  |  |
| `inquiries:read` | ✓ | ✓ | ✓ |  |  | ✓ |
| `inquiries:write` | ✓ | ✓ | ✓ |  |  |  |
| `inquiries:assign` | ✓ | ✓ | ✓ |  |  |  |
| `inquiries:convert` | ✓ | ✓ | ✓ |  |  |  |
| `inquiries:delete` | ✓ | ✓ |  |  |  |  |
| `lead-scoring:read` | ✓ | ✓ | ✓ |  |  | ✓ |
| `reservations:read` | ✓ | ✓ | ✓ |  | ✓ | ✓ |
| `reservations:write` | ✓ | ✓ | ✓ |  |  |  |
| `reservations:convert` | ✓ | ✓ | ✓ |  |  |  |
| `reservations:deposit` | ✓ | ✓ | ✓ |  | ✓ |  |
| `sales:read` | ✓ | ✓ | ✓ |  | ✓ |  |
| `sales:create` | ✓ | ✓ | ✓ |  |  |  |
| `sales:update` | ✓ | ✓ |  |  |  |  |
| `sales:delete` | ✓ |  |  |  |  |  |
| `sales:totals` | ✓ | ✓ |  |  | ✓ |  |
| `transactions:read` | ✓ | ✓ |  |  | ✓ |  |
| `transactions:create` | ✓ | ✓ |  |  | ✓ |  |
| `transactions:update` | ✓ |  |  |  | ✓ |  |
| `transactions:delete` | ✓ |  |  |  |  |  |
| `employees:lookup` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `employees:read` | ✓ | ✓ |  |  |  |  |
| `employees:write` | ✓ | ✓ |  |  |  |  |
| `employees:delete` | ✓ | ✓ |  |  |  |  |
| `tasks:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `tasks:write` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `tasks:assign` | ✓ | ✓ |  |  |  | ✓ |
| `tasks:delete` | ✓ | ✓ |  |  |  | ✓ |
| `tasks:statistics` | ✓ | ✓ |  |  |  | ✓ |
| `events:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `events:write` | ✓ | ✓ | ✓ |  |  | ✓ |
| `events:delete` | ✓ | ✓ | ✓ |  |  | ✓ |
| `files:read` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `files:upload` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `files:archive` | ✓ | ✓ |  |  |  | ✓ |
| `files:delete` | ✓ | ✓ |  |  |  |  |
| `files:admin` | ✓ | ✓ |  |  |  |  |
| `dashboards:admin` | ✓ | ✓ |  |  |  |  |
| `dashboards:sales` | ✓ | ✓ | ✓ |  |  |  |
| `dashboards:inspector` | ✓ | ✓ |  | ✓ |  |  |
| `dashboards:finance` | ✓ | ✓ |  |  | ✓ |  |
| `dashboards:store-manager` | ✓ | ✓ |  |  |  | ✓ |
| `notifications:admin` | ✓ | ✓ |  |  |  |  |
| `notification-templates:read` | ✓ | ✓ |  |  |  |  |
| `notification-templates:write` | ✓ | ✓ |  |  |  |  |
| `notification-templates:delete` | ✓ |  |  |  |  |  |
| `audit-logs:read` | ✓ | ✓ |  |  |  |  |
| `rbac:read` | ✓ | ✓ |  |  |  |  |
| `rbac:roles:assign` | ✓ | ✓ |  |  |  |  |
| `rbac:scopes:manage` | ✓ | ✓ |  |  |  |  |
| `rbac:acl:manage` | ✓ | ✓ |  |  |  |  |
| `rbac:acl:purge` | ✓ |  |  |  |  |  |
| `rbac:permissions:grant` | ✓ |  |  |  |  |  |
| **Total** | 75 | 69 | 27 | 15 | 20 | 27 |

### 4.3 Seed accounts (development)

All use the password `admin123` (V2, V7, V8) and work **only with the `dev` profile**. In every other profile they are disabled at startup (`DemoAccountsFlywayCallback`); create the first administrator with `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` (see [Authentication: first administrator](../auth/README.md#first-administrator-outside-dev)).

| Email | Role |
|-------|------|
| `superadmin@wheelshift.com` (employee 100) | SUPER_ADMIN |
| `admin@wheelshift.com` | ADMIN |
| `sales.manager@wheelshift.com` | SALES |
| `inspector@wheelshift.com` | INSPECTOR |
| `finance@wheelshift.com` | FINANCE |
| `store@wheelshift.com` | STORE_MANAGER |

---

## 5. Endpoint → permission

Generated from the controllers' `@PreAuthorize` annotations by `scripts/rbac_doc_tables.py endpoints` (all under `/api/v1`). "Or (record ACL)" means a matching ACL grant on that record also lets the call through. "Roles by default" is who holds the permission through the matrix; anyone can additionally get it through a custom grant. "Signed-in (self-service)" endpoints act on the caller's own data; where they take a recipient, non-owners need `notifications:admin`.

#### Authentication

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /auth/login` | public |  |  |
| `POST /auth/refresh` | public (refresh token in the body) |  |  |
| `POST /auth/forgot-password` | public |  |  |
| `POST /auth/reset-password` | public (token from the email) |  |  |
| `GET /auth/me` | signed-in (self-service, token checked in the controller) |  | all |
| `PUT /auth/me/password` | signed-in (self-service, token checked in the controller) |  | all |
| `PUT /auth/me/profile` | signed-in (self-service, token checked in the controller) |  | all |
| `GET /auth/validate-session` | public |  |  |
| `POST /auth/logout-all` | signed-in (self-service, token checked in the controller) |  | all |
| `POST /auth/logout` | public |  |  |

#### Cars

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /cars` | `cars:write` |  | SA, AD, SM |
| `PUT /cars/{id}` | `cars:write` | ACL WRITE on CAR | SA, AD, SM |
| `GET /cars/{id}` | `cars:read` |  | all |
| `GET /cars` | `cars:read` |  | all |
| `DELETE /cars/{id}` | `cars:delete` |  | SA, AD |
| `GET /cars/search` | `cars:read` |  | all |
| `GET /cars/status/{status}` | `cars:read` |  | all |
| `GET /cars/location/{locationId}` | `cars:read` |  | all |
| `GET /cars/{id}/movements` | `cars:read` |  | all |
| `POST /cars/{id}/move` | `cars:write` |  | SA, AD, SM |
| `PUT /cars/{id}/status` | `cars:write` |  | SA, AD, SM |
| `GET /cars/statistics` | `inventory:statistics` |  | SA, AD, SM |
| `GET /cars/inventory-value` | `inventory:value` |  | SA, AD |

#### Motorcycles

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /motorcycles` | `motorcycles:write` |  | SA, AD, SM |
| `PUT /motorcycles/{id}` | `motorcycles:write` |  | SA, AD, SM |
| `GET /motorcycles/{id}` | `motorcycles:read` |  | all |
| `GET /motorcycles` | `motorcycles:read` |  | all |
| `DELETE /motorcycles/{id}` | `motorcycles:delete` |  | SA, AD |
| `GET /motorcycles/search` | `motorcycles:read` |  | all |
| `GET /motorcycles/vin/{vinNumber}` | `motorcycles:read` |  | all |
| `GET /motorcycles/registration/{registrationNumber}` | `motorcycles:read` |  | all |
| `GET /motorcycles/status/{status}` | `motorcycles:read` |  | all |
| `GET /motorcycles/location/{locationId}` | `motorcycles:read` |  | all |
| `GET /motorcycles/model/{modelId}` | `motorcycles:read` |  | all |
| `GET /motorcycles/available` | `motorcycles:read` |  | all |
| `GET /motorcycles/needing-attention` | `motorcycles:read` |  | all |
| `GET /motorcycles/recent` | `motorcycles:read` |  | all |
| `GET /motorcycles/price-range` | `motorcycles:read` |  | all |
| `GET /motorcycles/{id}/movements` | `motorcycles:read` |  | all |
| `POST /motorcycles/{id}/move` | `motorcycles:write` |  | SA, AD, SM |
| `PUT /motorcycles/{id}/status` | `motorcycles:write` |  | SA, AD, SM |
| `GET /motorcycles/inventory-value` | `inventory:value` |  | SA, AD |
| `GET /motorcycles/average-price` | `inventory:statistics` |  | SA, AD, SM |
| `GET /motorcycles/count/{status}` | `inventory:statistics` |  | SA, AD, SM |
| `GET /motorcycles/exists/vin/{vinNumber}` | `motorcycles:write` |  | SA, AD, SM |
| `GET /motorcycles/exists/registration/{registrationNumber}` | `motorcycles:write` |  | SA, AD, SM |

#### Vehicle models

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /car-models` | `vehicle-models:write` |  | SA, AD |
| `PUT /car-models/{id}` | `vehicle-models:write` |  | SA, AD |
| `GET /car-models/{id}` | `vehicle-models:read` |  | all |
| `GET /car-models` | `vehicle-models:read` |  | all |
| `DELETE /car-models/{id}` | `vehicle-models:delete` |  | SA, AD |
| `GET /car-models/search` | `vehicle-models:read` |  | all |
| `GET /car-models/makes` | `vehicle-models:read` |  | all |
| `GET /car-models/models` | `vehicle-models:read` |  | all |
| `GET /car-models/variants` | `vehicle-models:read` |  | all |
| `GET /car-models/fuel-types` | `vehicle-models:read` |  | all |
| `GET /car-models/body-types` | `vehicle-models:read` |  | all |
| `POST /motorcycle-models` | `vehicle-models:write` |  | SA, AD |
| `PUT /motorcycle-models/{id}` | `vehicle-models:write` |  | SA, AD |
| `GET /motorcycle-models/{id}` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models` | `vehicle-models:read` |  | all |
| `DELETE /motorcycle-models/{id}` | `vehicle-models:delete` |  | SA, AD |
| `GET /motorcycle-models/search` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/makes` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/models` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/variants` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/fuel-types` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/vehicle-types` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/active` | `vehicle-models:read` |  | all |
| `GET /motorcycle-models/exists/{id}` | `vehicle-models:read` |  | all |

#### Storage locations

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /storage-locations` | `storage:create` |  | SA, AD |
| `PUT /storage-locations/{id}` | `storage:update` |  | SA, AD, SM |
| `GET /storage-locations/{id}` | `storage:read` |  | all |
| `GET /storage-locations` | `storage:read` |  | all |
| `GET /storage-locations/available` | `storage:read` |  | all |
| `DELETE /storage-locations/{id}` | `storage:delete` |  | SA, AD |
| `GET /storage-locations/{id}/cars` | `storage:read` |  | all |
| `GET /storage-locations/{id}/motorcycles` | `storage:read` |  | all |
| `GET /storage-locations/{id}/capacity-check` | `storage:read` |  | all |

#### Inspections

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /car-inspections` | `inspections:create` |  | SA, AD, IN, SM |
| `PUT /car-inspections/{id}` | `inspections:update` |  | SA, AD, IN |
| `GET /car-inspections/{id}` | `inspections:read` |  | all |
| `GET /car-inspections` | `inspections:read` |  | all |
| `DELETE /car-inspections/{id}` | `inspections:delete` |  | SA, AD |
| `GET /car-inspections/car/{carId}` | `inspections:read` |  | all |
| `GET /car-inspections/car/{carId}/latest` | `inspections:read` |  | all |
| `GET /car-inspections/employee/{employeeId}` | `inspections:read` |  | all |
| `GET /car-inspections/date-range` | `inspections:read` |  | all |
| `GET /car-inspections/requiring-inspection` | `inspections:read` |  | all |
| `POST /motorcycle-inspections` | `inspections:create` |  | SA, AD, IN, SM |
| `PUT /motorcycle-inspections/{id}` | `inspections:update` |  | SA, AD, IN |
| `GET /motorcycle-inspections/{id}` | `inspections:read` |  | all |
| `GET /motorcycle-inspections` | `inspections:read` |  | all |
| `DELETE /motorcycle-inspections/{id}` | `inspections:delete` |  | SA, AD |
| `GET /motorcycle-inspections/motorcycle/{motorcycleId}` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/motorcycle/{motorcycleId}/latest` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/inspector/{inspectorId}` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/date-range` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/failed` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/requiring-repair` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/accident-history` | `inspections:read` |  | all |
| `GET /motorcycle-inspections/condition/{condition}` | `inspections:read` |  | all |

#### Clients

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /clients` | `clients:write` |  | SA, AD, SL |
| `PUT /clients/{id}` | `clients:write` | ACL WRITE on CLIENT | SA, AD, SL |
| `GET /clients/{id}` | `clients:read` |  | all |
| `GET /clients` | `clients:read` |  | all |
| `DELETE /clients/{id}` | `clients:delete` |  | SA, AD |
| `GET /clients/lookup` | `clients:read` |  | all |
| `GET /clients/search` | `clients:read` |  | all |
| `GET /clients/status/{status}` | `clients:read` |  | all |
| `GET /clients/top-buyers` | `clients:read` |  | all |
| `PUT /clients/{id}/status` | `clients:write` |  | SA, AD, SL |
| `GET /clients/statistics` | `clients:statistics` |  | SA, AD |

#### Inquiries

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /inquiries` | `inquiries:write` |  | SA, AD, SL |
| `PUT /inquiries/{id}` | `inquiries:write` | ACL WRITE on INQUIRY | SA, AD, SL |
| `GET /inquiries/{id}` | `inquiries:read` | ACL READ on INQUIRY | SA, AD, SL, SM |
| `GET /inquiries` | `inquiries:read` |  | SA, AD, SL, SM |
| `DELETE /inquiries/{id}` | `inquiries:delete` |  | SA, AD |
| `GET /inquiries/search` | `inquiries:read` |  | SA, AD, SL, SM |
| `GET /inquiries/status/{status}` | `inquiries:read` |  | SA, AD, SL, SM |
| `GET /inquiries/client/{clientId}` | `inquiries:read` |  | SA, AD, SL, SM |
| `PUT /inquiries/{id}/status` | `inquiries:write` |  | SA, AD, SL |
| `POST /inquiries/{id}/convert-to-reservation` | `inquiries:convert` |  | SA, AD, SL |
| `GET /inquiries/statistics` | `inquiries:read` |  | SA, AD, SL, SM |
| `PUT /inquiries/{id}/assign` | `inquiries:assign` |  | SA, AD, SL |
| `GET /lead-scoring/inquiries/{inquiryId}` | `lead-scoring:read` |  | SA, AD, SL, SM |
| `POST /lead-scoring/inquiries/batch` | `lead-scoring:read` |  | SA, AD, SL, SM |

#### Reservations

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /reservations` | `reservations:write` |  | SA, AD, SL |
| `PUT /reservations/{id}` | `reservations:write` | ACL WRITE on RESERVATION | SA, AD, SL |
| `GET /reservations/{id}` | `reservations:read` | ACL READ on RESERVATION | SA, AD, SL, FI, SM |
| `GET /reservations` | `reservations:read` |  | SA, AD, SL, FI, SM |
| `GET /reservations/status/{status}` | `reservations:read` |  | SA, AD, SL, FI, SM |
| `GET /reservations/client/{clientId}` | `reservations:read` |  | SA, AD, SL, FI, SM |
| `GET /reservations/active` | `reservations:read` |  | SA, AD, SL, FI, SM |
| `GET /reservations/expiring` | `reservations:read` |  | SA, AD, SL, FI, SM |
| `POST /reservations/{id}/convert-to-sale` | `reservations:convert` |  | SA, AD, SL |
| `POST /reservations/{id}/cancel` | `reservations:write` |  | SA, AD, SL |
| `PUT /reservations/{id}/deposit-status` | `reservations:deposit` |  | SA, AD, SL, FI |

#### Sales

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /sales` | `sales:create` |  | SA, AD, SL |
| `PUT /sales/{id}` | `sales:update` | ACL WRITE on SALE | SA, AD |
| `GET /sales/{id}` | `sales:read` | ACL READ on SALE | SA, AD, SL, FI |
| `GET /sales` | `sales:read` |  | SA, AD, SL, FI |
| `DELETE /sales/{id}` | `sales:delete` |  | SA |
| `GET /sales/client/{clientId}` | `sales:read` |  | SA, AD, SL, FI |
| `GET /sales/employee/{employeeId}` | `sales:read` |  | SA, AD, SL, FI |
| `GET /sales/date-range` | `sales:read` |  | SA, AD, SL, FI |
| `GET /sales/revenue/total` | `sales:totals` |  | SA, AD, FI |
| `GET /sales/commission/total` | `sales:totals` |  | SA, AD, FI |
| `GET /sales/employee/{employeeId}/performance` | `sales:read` |  | SA, AD, SL, FI |

#### Financial transactions

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /financial-transactions` | `transactions:create` |  | SA, AD, FI |
| `PUT /financial-transactions/{id}` | `transactions:update` | ACL WRITE on TRANSACTION | SA, FI |
| `GET /financial-transactions/{id}` | `transactions:read` | ACL READ on TRANSACTION | SA, AD, FI |
| `GET /financial-transactions` | `transactions:read` |  | SA, AD, FI |
| `DELETE /financial-transactions/{id}` | `transactions:delete` |  | SA |
| `GET /financial-transactions/search` | `transactions:read` |  | SA, AD, FI |
| `GET /financial-transactions/sale/{saleId}` | `transactions:read` |  | SA, AD, FI |
| `GET /financial-transactions/type/{transactionType}` | `transactions:read` |  | SA, AD, FI |
| `GET /financial-transactions/payment-method/{paymentMethod}` | `transactions:read` |  | SA, AD, FI |
| `GET /financial-transactions/date-range` | `transactions:read` |  | SA, AD, FI |
| `GET /financial-transactions/total-by-type/{transactionType}` | `transactions:read` |  | SA, AD, FI |
| `GET /financial-transactions/summary` | `transactions:read` |  | SA, AD, FI |

#### Employees

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /employees` | `employees:write` |  | SA, AD |
| `PUT /employees/{id}` | `employees:write` |  | SA, AD |
| `GET /employees/{id}` | `employees:lookup` |  | all |
| `GET /employees` | `employees:read` |  | SA, AD |
| `DELETE /employees/{id}` | `employees:delete` |  | SA, AD |
| `GET /employees/search` | `employees:read` |  | SA, AD |
| `GET /employees/role/{role}` | `employees:read` |  | SA, AD |
| `GET /employees/lookup` | `employees:lookup` |  | all |
| `GET /employees/active` | `employees:read` |  | SA, AD |
| `PUT /employees/{id}/status` | `employees:write` |  | SA, AD |
| `PUT /employees/{id}/password` | `employees:write` |  | SA, AD |
| `GET /employees/{id}/performance` | `employees:read` |  | SA, AD |

#### Tasks

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /tasks` | `tasks:write` |  | all |
| `PUT /tasks/{id}` | `tasks:write` |  | all |
| `GET /tasks/{id}` | `tasks:read` |  | all |
| `GET /tasks` | `tasks:read` |  | all |
| `DELETE /tasks/{id}` | `tasks:delete` |  | SA, AD, SM |
| `GET /tasks/search` | `tasks:read` |  | all |
| `GET /tasks/employee/{employeeId}` | `tasks:read` |  | all |
| `GET /tasks/status/{status}` | `tasks:read` |  | all |
| `GET /tasks/priority/{priority}` | `tasks:read` |  | all |
| `GET /tasks/board` | `tasks:read` |  | all |
| `GET /tasks/overdue` | `tasks:read` |  | all |
| `PUT /tasks/{id}/status` | `tasks:write` |  | all |
| `PUT /tasks/{id}/assign` | `tasks:assign` |  | SA, AD, SM |
| `DELETE /tasks/{id}/assignee` | `tasks:assign` |  | SA, AD, SM |
| `GET /tasks/statistics` | `tasks:statistics` |  | SA, AD, SM |

#### Events

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /events` | `events:write` |  | SA, AD, SL, SM |
| `PUT /events/{id}` | `events:write` |  | SA, AD, SL, SM |
| `GET /events/{id}` | `events:read` |  | all |
| `GET /events` | `events:read` |  | all |
| `DELETE /events/{id}` | `events:delete` |  | SA, AD, SL, SM |
| `GET /events/employee/{employeeId}` | `events:read` |  | all |
| `GET /events/client/{clientId}` | `events:read` |  | all |
| `GET /events/date-range` | `events:read` |  | all |
| `GET /events/upcoming` | `events:read` |  | all |
| `GET /events/today` | `events:read` |  | all |
| `GET /events/search` | `events:read` |  | all |

#### Files

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /files/upload` | `files:upload` |  | all |
| `POST /files/upload/batch` | `files:upload` |  | all |
| `GET /files/{fileId}` | `files:read` |  | all |
| `GET /files/public/{fileId}` | public (signed, expiring URL) |  |  |
| `GET /files/{fileId}/metadata` | `files:read` |  | all |
| `GET /files` | `files:read` |  | all |
| `GET /files/type/{fileType}` | `files:read` |  | all |
| `GET /files/source/{uploadSource}` | `files:read` |  | all |
| `GET /files/user/{uploadedBy}` | `files:read` |  | all |
| `POST /files/batch-metadata` | `files:read` |  | all |
| `DELETE /files/{fileId}/soft` | `files:delete` |  | SA, AD |
| `DELETE /files/{fileId}/hard` | `files:delete` |  | SA, AD |
| `PUT /files/{fileId}/archive` | `files:archive` |  | SA, AD, SM |
| `PUT /files/{fileId}/restore` | `files:archive` |  | SA, AD, SM |
| `GET /files/statistics` | `files:admin` |  | SA, AD |
| `POST /files/cleanup` | `files:admin` |  | SA, AD |

#### Dashboards

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `GET /dashboard/admin` | `dashboards:admin` |  | SA, AD |
| `GET /dashboard/sales` | `dashboards:sales` |  | SA, AD, SL |
| `GET /dashboard/inspector` | `dashboards:inspector` |  | SA, AD, IN |
| `GET /dashboard/finance` | `dashboards:finance` |  | SA, AD, FI |
| `GET /dashboard/store-manager` | `dashboards:store-manager` |  | SA, AD, SM |
| `GET /dashboard/me` | signed-in (self-service) |  | all |

#### Notifications

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `POST /notifications/events` | `notifications:admin` |  | SA, AD |
| `POST /notifications/jobs` | `notifications:admin` |  | SA, AD |
| `GET /notifications/events` | `notifications:admin` |  | SA, AD |
| `GET /notifications/me` | signed-in (self-service) |  | all |
| `GET /notifications/me/unread-count` | signed-in (self-service) |  | all |
| `GET /notifications/me/stats` | signed-in (self-service) |  | all |
| `PUT /notifications/me/read-all` | signed-in (self-service) |  | all |
| `POST /notifications/stream-ticket` | signed-in (self-service) |  | all |
| `GET /notifications/stream/me` | signed-in (self-service) |  | all |
| `GET /notifications/recipient/{recipientType}/{recipientId}` | signed-in (self-service) |  | all |
| `GET /notifications/{id}` | signed-in (self-service) |  | all |
| `PUT /notifications/{id}/read` | signed-in (self-service) |  | all |
| `PUT /notifications/recipient/{recipientType}/{recipientId}/read-all` | signed-in (self-service) |  | all |
| `GET /notifications/recipient/{recipientType}/{recipientId}/stats` | signed-in (self-service) |  | all |
| `GET /notifications/recipient/{recipientType}/{recipientId}/unread-count` | signed-in (self-service) |  | all |
| `GET /notifications/stream/{recipientType}/{recipientId}` | signed-in (self-service) |  | all |
| `GET /notifications/preferences/me` | signed-in (self-service) |  | all |
| `PUT /notifications/preferences/me` | signed-in (self-service) |  | all |
| `POST /notifications/preferences` | signed-in (self-service) |  | all |
| `GET /notifications/preferences/{id}` | signed-in (self-service) |  | all |
| `GET /notifications/preferences/principal/{principalType}/{principalId}` | signed-in (self-service) |  | all |
| `DELETE /notifications/preferences/{id}` | signed-in (self-service) |  | all |
| `GET /notifications/preferences` | `notifications:admin` |  | SA, AD |
| `POST /notifications/templates` | `notification-templates:write` |  | SA, AD |
| `GET /notifications/templates/{id}` | `notification-templates:read` |  | SA, AD |
| `GET /notifications/templates/latest` | `notification-templates:read` |  | SA, AD |
| `GET /notifications/templates` | `notification-templates:read` |  | SA, AD |
| `GET /notifications/templates/channel/{channel}` | `notification-templates:read` |  | SA, AD |
| `PUT /notifications/templates/{id}` | `notification-templates:write` |  | SA, AD |
| `DELETE /notifications/templates/{id}` | `notification-templates:delete` |  | SA |
| `POST /notifications/me/devices` | signed-in (self-service) |  | all |
| `GET /notifications/me/devices` | signed-in (self-service) |  | all |
| `DELETE /notifications/me/devices/{id}` | signed-in (self-service) |  | all |

#### Audit logs

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `GET /audit-logs` | `audit-logs:read` |  | SA, AD |

#### Reference data

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `GET /meta/enums` | signed-in (self-service) |  | all |
| `GET /meta/file-types` | signed-in (self-service) |  | all |

#### Recommendations

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `GET /recommendations/cars/{id}/similar` | `cars:read` |  | all |
| `GET /recommendations/motorcycles/{id}/similar` | `motorcycles:read` |  | all |

#### RBAC administration

| Endpoint | Permission | Or (record ACL) | Roles by default |
|---|---|---|---|
| `GET /rbac/employees/{employeeId}/scopes` | `rbac:read` |  | SA, AD |
| `GET /rbac/employees/scopes/{scopeId}` | `rbac:read` |  | SA, AD |
| `POST /rbac/employees/{employeeId}/scopes` | `rbac:scopes:manage` |  | SA, AD |
| `PUT /rbac/employees/scopes/{scopeId}` | `rbac:scopes:manage` |  | SA, AD |
| `DELETE /rbac/employees/scopes/{scopeId}` | `rbac:scopes:manage` |  | SA, AD |
| `POST /rbac/employee-permissions/employees/{employeeId}` | `rbac:permissions:grant` |  | SA |
| `DELETE /rbac/employee-permissions/employees/{employeeId}/permissions/{permission}` | `rbac:permissions:grant` |  | SA |
| `GET /rbac/employee-permissions/employees/{employeeId}` | `rbac:read` |  | SA, AD |
| `GET /rbac/employee-permissions/employees/{employeeId}/permission-names` | `rbac:read` |  | SA, AD |
| `DELETE /rbac/employee-permissions/employees/{employeeId}` | `rbac:permissions:grant` |  | SA |
| `GET /rbac/employee-permissions/{id}` | `rbac:read` |  | SA, AD |
| `GET /rbac/employees/{employeeId}/roles` | `rbac:read` |  | SA, AD |
| `POST /rbac/employees/{employeeId}/roles/{roleId}` | `rbac:roles:assign` |  | SA, AD |
| `DELETE /rbac/employees/{employeeId}/roles/{roleId}` | `rbac:roles:assign` |  | SA, AD |
| `GET /rbac/permissions` | `rbac:read` |  | SA, AD |
| `GET /rbac/permissions/matrix` | `rbac:read` |  | SA, AD |
| `GET /rbac/permissions/{permissionId}` | `rbac:read` |  | SA, AD |
| `GET /rbac/permissions/name/{name}` | `rbac:read` |  | SA, AD |
| `GET /rbac/permissions/role/{roleId}` | `rbac:read` |  | SA, AD |
| `GET /rbac/permissions/employee/{employeeId}` | `rbac:read` |  | SA, AD |
| `GET /rbac/acl/{resourceType}/{resourceId}` | `rbac:read` |  | SA, AD |
| `POST /rbac/acl/{resourceType}/{resourceId}` | `rbac:acl:manage` |  | SA, AD |
| `DELETE /rbac/acl/{aclId}` | `rbac:acl:manage` |  | SA, AD |
| `DELETE /rbac/acl/{resourceType}/{resourceId}` | `rbac:acl:purge` |  | SA |
| `GET /rbac/roles/{roleId}` | `rbac:read` |  | SA, AD |
| `GET /rbac/roles/name/{name}` | `rbac:read` |  | SA, AD |
| `GET /rbac/roles` | `rbac:read` |  | SA, AD |

---

## 6. Data scopes by module

`SUPER_ADMIN` and calls without an authenticated employee (schedulers, internal calls) are never restricted. For everyone else, each module applies the scope types below; a module ignores a scope type marked "–". All restrictions that apply are combined with AND.

| Module | LOCATION | ASSIGNMENT | DEPARTMENT |
|---|---|---|---|
| Cars, motorcycles (+ inventory statistics, inventory value, motorcycle counts/average price) | vehicle's storage location | – | – |
| Vehicle movement history (`/cars/{id}/movements`, `/motorcycles/{id}/movements`) | the vehicle's current location (403 otherwise; car ACL READ overrides) | – | – |
| Storage locations (list, available list, detail, update, delete, capacity, vehicles at location) | the location itself | – | – |
| Car & motorcycle inspections (all lists incl. date range, inspector, failed, requiring repair, accident history, condition; by vehicle, latest, create on a vehicle) | inspected vehicle's location | – | – |
| Inquiries (+ statistics) | vehicle's location; inquiries with no vehicle are not location-bound | assigned employee = me | assigned employee's department |
| AI lead scoring | same as inquiries: a single inquiry outside the scope → 403; a batch scores only visible inquiries and lists the others in `failedIds` | as inquiries | as inquiries |
| AI similar vehicles (`/recommendations/.../similar`) | source vehicle's location (403 otherwise); suggestions outside the scope are left out | – | – |
| Tasks (+ statistics, board) | – (no vehicle) | assignee = me | assignee's department |
| Sales (+ total revenue/commission) | vehicle's location | selling employee = me | selling employee's department |
| Reservations (+ expiring list) | vehicle's location | the reservation's client is one of "my clients" | client is one of my department's clients |
| Clients (+ lookup, top buyers, statistics) | – (clients can buy at any branch) | "my clients": a client with an inquiry assigned to me or a sale by me, plus clients with no inquiry and no sale yet (new/unclaimed) | same, with owners in my departments |
| Financial transactions (+ search, by type/date, totals, financial summary incl. sales by payment method) | vehicle's location; rows with no vehicle are not location-bound | – | – |
| Events | linked vehicle's location; events with no vehicle are not location-bound | events I attend | events with an attendee in my departments |
| Employees directory (list, search, by role, active, lookup, by id, performance) | – | – | employee's department; you always see yourself |
| Dashboards (all five + `/dashboard/me`; finance "recent transactions" = the 5 latest visible by date) | every widget uses the rules above | personal widgets already count only your own records | as above |

Other rules:

- **By id.** Reading, updating or deleting a single record outside the scope → **403 `DATA_SCOPE_DENIED`**. An ACL READ grant on that record overrides it for `CAR`, `CLIENT`, `INQUIRY`, `RESERVATION`, `SALE` and `TRANSACTION`.
- **Creates.** Creating a sale or reservation, or an inspection or ledger row on a vehicle, outside the scope is also denied (403 `DATA_SCOPE_DENIED`). Creating or moving a car/motorcycle into a location outside the scope is denied.
- **Vehicles without a location** are hidden under a LOCATION INCLUDE but visible under EXCLUDE-only scopes. Unparseable LOCATION INCLUDE values fail closed.
- **Uniqueness checks** (`existsByVin` and similar) are deliberately not scoped, so a duplicate VIN is still reported even when the other vehicle is outside the scope.
- **Lists stay correct.** Scopes are applied inside the query (JPA specifications), so paging, `totalElements`, counts and sums only include visible records.
- **Dashboards** are cached per employee and cleared after any business write and after every scope, role, permission or ACL change (`DashboardCacheEvictionAspect`).

Tests: `ScopeSpecificationsJpaTest` runs the specifications against an in-memory H2 database; `DataScopeEverywhereTest`, `DataScopeEnforcementTest`, `DataScopeReadPathsTest`, `VehicleMovementServiceImplTest` and `DataScopeFilterImplTest` cover the guards.


---

## 7. Administration rules: guards and validation

![RBAC administration guards](../images/rbac-admin-guards.png)

### 7.1 Who may change whose access

Every RBAC write first needs the endpoint's permission (`rbac:roles:assign`, `rbac:permissions:grant`, `rbac:scopes:manage`, `rbac:acl:manage`, `rbac:acl:purge`). Then `RbacAdministrationGuard` applies these rules, in this order. The acting employee is always the authenticated one (the old `X-Employee-Id` header for ACL `grantedBy` is gone).

| Rule | Applies to | Error |
|------|-----------|-------|
| Nobody changes their **own** roles, custom permissions, data scopes or ACL grants — not even a SUPER_ADMIN. For ACLs, granting to or revoking from a **role you hold** counts as self-modification (non-SUPER_ADMIN) | roles, grants, scopes, ACLs | 403 `SELF_MODIFICATION_FORBIDDEN` |
| Only a SUPER_ADMIN changes a **SUPER_ADMIN's** roles, custom permissions, data scopes or ACL grants, or ACL grants of the SUPER_ADMIN role | roles, grants, scopes, ACLs | 403 `SUPER_ADMIN_PROTECTED` |
| Only a SUPER_ADMIN edits, re-passwords, changes the status of or deletes a **SUPER_ADMIN's account** (`PUT /employees/{id}`, `PUT /employees/{id}/status`, `DELETE /employees/{id}`) | employee accounts | 403 `SUPER_ADMIN_PROTECTED` |
| Only a SUPER_ADMIN assigns or removes the **SUPER_ADMIN or ADMIN** role | roles | 403 `PRIVILEGED_ROLE_FORBIDDEN` |
| Only a SUPER_ADMIN grants or revokes **`rbac:*`** permissions | custom grants | 403 `RBAC_PERMISSION_GRANT_FORBIDDEN` |
| Anyone else grants or revokes only permissions **they hold** themselves | custom grants | 403 `PERMISSION_NOT_HELD` |
| The **last SUPER_ADMIN** keeps the role; the last *active* SUPER_ADMIN cannot be deactivated or suspended; the last SUPER_ADMIN cannot be deleted | roles, status, delete | 409 `LAST_SUPER_ADMIN` |
| An employee cannot set their own status to INACTIVE/SUSPENDED | status | 409 `SELF_STATUS_CHANGE_FORBIDDEN` |

With the default matrix only SUPER_ADMIN holds `rbac:permissions:grant`, so in practice only a SUPER_ADMIN grants custom permissions; the "only what you hold, never `rbac:*`" rule applies if a SUPER_ADMIN delegates the grant permission to someone.

Every change is audited at **CRITICAL** level (`ASSIGN_ROLE`, `REMOVE_ROLE`, `GRANT_PERMISSION`, `REVOKE_PERMISSION`, `REVOKE_ALL_PERMISSIONS`, `CREATE/UPDATE/DELETE_DATA_SCOPE`, `CREATE_ACL`, `DELETE_ACL`, `DELETE_ALL_ACL`; employee `UPDATE`, `STATUS_CHANGE`, `DELETE`), with the acting employee as `performedBy`. Adding a data scope also sends a `DATA_SCOPE_CHANGED` notification to the employee. Dashboards are re-computed after any RBAC write.

### 7.2 Custom grants

- Only catalog permissions can be granted. The body is `{"permission": "clients:read", "reason": "…"}` (`permissionId` is still accepted). Anything else → **422 `UNKNOWN_PERMISSION`**; granting twice → 409 `DUPLICATE_RESOURCE`.
- A grant takes effect on the employee's next request (authorities are rebuilt per request) and shows up in their `/auth/me` `permissions` and in `allowedActions`.
- Revoke by code or row id: `DELETE /rbac/employee-permissions/employees/{id}/permissions/{clients:read | 42}`. Revoking follows the same rules as granting.
- Granting a permission the employee already has through a role is allowed (it keeps working if the role is removed later).

### 7.3 Validation

| Input | Rule | Error |
|-------|------|-------|
| Permission code | Must be in `PermissionCode` | 422 `UNKNOWN_PERMISSION` |
| Role id / employee id | Must exist | 404 `RESOURCE_NOT_FOUND` |
| Role assignment | Not already held / held when removing | 409 `ROLE_ALREADY_ASSIGNED` / `ROLE_NOT_ASSIGNED` |
| LOCATION scope value | Numeric id of an existing storage location; stored canonical (`"007"` → `"7"`) | 422 `INVALID_SCOPE_VALUE` |
| ASSIGNMENT scope value | `OWN` (any case; stored as `OWN`) | 422 `INVALID_SCOPE_VALUE` |
| DEPARTMENT scope value | Non-blank after trimming; stored trimmed | 422 `INVALID_SCOPE_VALUE` (blank is also 422 `VALIDATION_ERROR`) |
| Duplicate scope | Same type and (normalised) value for the employee | 409 `DUPLICATE_RESOURCE` |
| Scope update | Only `effect` and `description` change; a different type or value | 422 `SCOPE_TYPE_VALUE_IMMUTABLE` |
| ACL record | Must exist for the resource type | 404 `RESOURCE_NOT_FOUND` |
| ACL recipient | Employee or role must exist | 422 `ACL_SUBJECT_NOT_FOUND` |
| ACL access / types | Valid enum values | 400 `MALFORMED_REQUEST` / `INVALID_PARAMETER_TYPE` |
| Duplicate ACL | Same record, subject and access | 409 `DUPLICATE_RESOURCE` |

---

## 8. Administration API

All under `/api/v1`, all responses use the `ApiResponse` envelope; creates return 201, deletes 200.

| Purpose | Method & path | Body | Permission |
|---------|---------------|------|------------|
| List / get roles (with their permissions) | `GET /rbac/roles`, `/rbac/roles/{roleId}`, `/rbac/roles/name/{name}` | — | `rbac:read` |
| Permission catalog | `GET /rbac/permissions`, `/{id}`, `/name/{code}` | — | `rbac:read` |
| Role → permission matrix | `GET /rbac/permissions/matrix` | — | `rbac:read` |
| Permissions of a role / effective permissions of an employee | `GET /rbac/permissions/role/{roleId}`, `/rbac/permissions/employee/{employeeId}` | — | `rbac:read` |
| Employee roles | `GET /rbac/employees/{employeeId}/roles` | — | `rbac:read` |
| | `POST/DELETE /rbac/employees/{employeeId}/roles/{roleId}` | — | `rbac:roles:assign` + Section 7 |
| Custom grants | `GET /rbac/employee-permissions/employees/{employeeId}`, `/permission-names`, `GET /rbac/employee-permissions/{id}` | — | `rbac:read` |
| | `POST /rbac/employee-permissions/employees/{employeeId}` | `{permission, reason}` | `rbac:permissions:grant` + Section 7 |
| | `DELETE /rbac/employee-permissions/employees/{employeeId}/permissions/{codeOrId}`, `DELETE /rbac/employee-permissions/employees/{employeeId}` (all) | — | `rbac:permissions:grant` + Section 7 |
| Data scopes | `GET /rbac/employees/{employeeId}/scopes`, `GET /rbac/employees/scopes/{scopeId}` | — | `rbac:read` |
| | `POST /rbac/employees/{employeeId}/scopes`, `PUT/DELETE /rbac/employees/scopes/{scopeId}` | `{scopeType, scopeValue, effect, description}` | `rbac:scopes:manage` + Section 7 |
| Resource ACLs | `GET /rbac/acl/{resourceType}/{resourceId}` | — | `rbac:read` |
| | `POST /rbac/acl/{resourceType}/{resourceId}`, `DELETE /rbac/acl/{aclId}` | `{subjectType, subjectId, access, reason}` | `rbac:acl:manage` + Section 7 |
| | `DELETE /rbac/acl/{resourceType}/{resourceId}` (all for a record) | — | `rbac:acl:purge` |
| Session view | `GET /auth/me` | — | the employee |

**Removed** (roles and permissions are fixed in code): `POST /rbac/roles`, `PUT/DELETE /rbac/roles/{roleId}`, `POST/DELETE /rbac/roles/{roleId}/permissions/{permissionId}`, `POST /rbac/permissions`, `PUT/DELETE /rbac/permissions/{permissionId}`. Calling them now returns 405/404.

Example — give an inspector temporary access to inquiries, give a sales employee read access to one car, and limit them to location 3:

```bash
TOKEN=...   # SUPER_ADMIN (custom grants) or ADMIN (ACLs, scopes)
curl -X POST localhost:8080/api/v1/rbac/employee-permissions/employees/3 -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"permission":"inquiries:read","reason":"Covering the sales desk this week"}'

curl -X POST localhost:8080/api/v1/rbac/acl/CAR/42 -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"subjectType":"EMPLOYEE","subjectId":2,"access":"READ","reason":"Handling trade-in"}'

curl -X POST localhost:8080/api/v1/rbac/employees/2/scopes -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"scopeType":"LOCATION","scopeValue":"3","effect":"INCLUDE","description":"Main yard only"}'
```

---

## 9. Helper services and methods

| Class | Methods | Use it for |
|-------|---------|-----------|
| `security/CurrentEmployee` (static) | `get()`, `require()`, `requireId()` (401 when unauthenticated), `hasAuthority(code)`, `assertSelfOr(permission, targetIsEmployee, targetId)` | the signed-in employee; "own data or holder of a permission" checks |
| `security/Perm` | one `String` constant per catalog code | `@PreAuthorize` expressions and permission checks in code |
| `enums/rbac/PermissionCode` | `code()`, `group()`, `description()`, `resource()`, `action()`, `isRbacAdministration()`, `fromCode(String)` | the catalog |
| `security/RolePermissions` | `of(role)`, `grants(role, permission)`, `matrix()`, `effective(roles, customCodes)` | the matrix |
| `security/RecordAccess` (bean `recordAccess`) | `canRead(type, id)`, `canWrite(type, id)` | ACL alternative inside `@PreAuthorize` |
| `service/AuthorizationService` | `isSuperAdmin(id)`, `hasResourceAccess(id, type, resourceId, minAccess)` | ACL lookups behind `RecordAccess` |
| `service/rbac/DataScopeFilter` | `restriction()`, `check(predicate, type, id)`, `locationRestriction()`, `assignmentRestriction()`, `departmentRestriction()`, `assertLocationAllowed(...)`, `assertAssignedToCurrentEmployee(...)` | data scopes in services (Sections 6 and 10.3) |
| `service/rbac/RbacAdministrationGuard` | `assertMayModify(target, what)`, `assertMayManageRole(role)`, `assertMayGrant(permission)`, `assertNotLastSuperAdmin(target, role)`, `actorIsSuperAdmin()`, `actorHasRole(role)` | the rules of Section 7 |
| `service/rbac/PermissionService` | `getAllPermissions()`, `getRolePermissionMatrix()`, `getEmployeePermissions(id)` (effective codes), `describe(codes)`, `requireCatalogPermission(code)` | catalog reads |
| `service/rbac/RoleService` · `EmployeePermissionService` · `DataScopeService` · `ResourceACLService` | read methods plus the guarded writes of Section 8 | RBAC administration |
| `service/AllowedActionsService` | `forCar`, `forMotorcycle`, `forInquiry`, `forReservation`, `forTask` | UI action hints, computed from the caller's permissions and the record state |

`ScopeContext` (record) offers in-memory checks for loaded records (`allowsLocation`, `allowsVehicle`, `allowsOwner`); `ScopeSpecifications` (`utils/`) builds the JPA specifications (`vehicles`, `storageLocations`, `vehicleLocation`, `owner`, `attendee`, `employeeDirectory`, `clients`, `clientRelation`, `all`).

The former `AuthorizationHelperService`, `SessionService` and the role/permission helpers of `AuthorizationService` (`hasPermission`, `hasRole`, `hasLocationAccess`, `canAccessCar`, …) were removed: they read permissions from the database instead of the code matrix and duplicated `DataScopeFilter`.

---

## 10. Securing new code (developer checklist)

### 10.1 A new endpoint

```java
@PutMapping("/{id}/status")
@PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "')")             // 1. permission gate (compile-time constant)
public ResponseEntity<ApiResponse<Void>> updateStatus(@PathVariable Long id,
        @Valid @RequestBody StatusUpdateRequest<CarStatus> body) {    // 2. validated JSON body
    carService.updateCarStatus(id, body.getStatus());                // 3. scope guard + business rules + audit in the service
    return ResponseEntity.ok(ApiResponse.<Void>success("Car status updated", null));
}
```

Checklist:
1. Pick the permission the action belongs to from Section 4.1. Use `hasAuthority('" + Perm.X + "')`; never `hasRole`/`hasAnyRole` (the build fails: `EndpointAccessMatrixTest`).
2. Self-service endpoints on the caller's own data may use `isAuthenticated()` — add them to `SELF_SERVICE` in `EndpointAccessMatrixTest` and derive the employee from the token (`CurrentEmployee.requireId()`), or call `CurrentEmployee.assertSelfOr(...)`.
3. Per-record ACL exception (cars, clients, inquiries, reservations, sales, transactions only): `"hasAuthority('" + Perm.CARS_WRITE + "') or @recordAccess.canWrite('CAR', #id)"` — the parameter must be named `id`.
4. Add the endpoint to `ADDED` in `EndpointAccessMatrixTest` with the roles it should allow (the baseline file is historical; do not regenerate it).
5. Apply data scopes in the service (10.3) and add the module to Section 6.
6. If the endpoint has a button in the UI, mirror its permission in `AllowedActionsServiceImpl`.
7. Return DTOs, never entities; audit writes through `AuditService` (CRITICAL for security- and money-related changes).
8. Regenerate the table of Section 5 with `python scripts/rbac_doc_tables.py endpoints` (it lists every endpoint) and update the Postman collection.

### 10.2 A new permission

1. Add a constant to `security/Perm` and an entry to `enums/rbac/PermissionCode` (same name, a group and a description; `RolePermissionsTest` checks they match).
2. Add it to the roles that should hold it in `security/RolePermissions` (SUPER_ADMIN gets it automatically).
3. Use it in at least one `@PreAuthorize` (`EndpointAccessMatrixTest` fails on unused catalog entries).
4. No migration is needed: `RbacCatalogSyncServiceImpl` writes the new row and the role mapping at the next start.
5. Update Sections 4 and 5 of this document (`python scripts/rbac_doc_tables.py catalog|matrix|endpoints`).

Renaming or removing a permission works the same way; the synchroniser deletes the old row and any custom grants of it (each logged at WARN and audited as `REVOKE_PERMISSION`).

### 10.3 Applying data scopes to a new query

Inject `DataScopeFilter` and apply it in the **query**, not after loading a page. Build one specification per module from the parts that apply (Section 6) and AND them (this is `SaleServiceImpl`):

```java
static Specification<Sale> scopeSpec(ScopeContext scope) {
    return ScopeSpecifications.<Sale>vehicleLocation(scope, "car", "motorcycle")   // LOCATION
            .and(ScopeSpecifications.owner(scope, "employee"));                      // ASSIGNMENT + DEPARTMENT
}

Page<Sale> page = dataScopeFilter.restriction()
        .map(scope -> saleRepository.findAll(criteria.and(scopeSpec(scope)), pageable))  // restricted
        .orElseGet(() -> saleRepository.findAll(pageable));                               // unchanged
```

For by-id reads **and writes**, guard the loaded record with the same rules in memory:

```java
dataScopeFilter.check(scope -> scope.allowsVehicle(sale.getCar(), sale.getMotorcycle())
        && scope.allowsOwner(sale.getEmployee()), ResourceType.SALE, sale.getId());   // 403 DATA_SCOPE_DENIED, unless an ACL grants READ
```

When the rule cannot be checked in memory (e.g. "is this client one of my clients"), pass a predicate that runs `repository.exists(byId.and(spec(scope)))`. Conventions: the repository must extend `JpaSpecificationExecutor`; keep the original query for unrestricted employees; apply the same specification to counts, sums and dashboard widgets built from the same data; do not scope uniqueness checks such as `existsByVin`.

---

## 11. Database, start-up sync and data model

Authorization never reads the role/permission tables: authorities come from the code. The tables exist for listings, for SQL inspection and because custom grants reference permission rows.

**Start-up sync.** `RbacCatalogSyncServiceImpl` (an `ApplicationRunner`, property `wheelshift.rbac.sync-on-startup`, default `true`) runs in one transaction at every start and is idempotent:

1. upserts every `PermissionCode` into `permissions` (`name`, `resource`, `action`, `description`);
2. makes sure each `RoleType` has a system row in `roles` and sets its `role_permissions` to exactly the matrix;
3. deletes permission rows that are not in the catalog — first their custom grants in `employee_permissions` (each logged at WARN and audited as `REVOKE_PERMISSION`), then the rows (and their `role_permissions`).

On the first start after this change that removes the V5 seed names that are no longer used (`cars:manage`, `car_models:*`, `storage:manage`, `employees:manage`, `reports:*`, `settings:*`, `acl:*`, `audit:read`, `inspections:write`, `transactions:write`, `sales:write`, …) and adds the new ones. A failure is logged and does not stop the application (authorization is unaffected). There is no Flyway migration for this, and therefore no rollback script: nothing in the schema changes. To restore the old rows, re-run the INSERTs of `V5__Seed_RBAC_Data.sql` with the sync disabled.

| Table | Columns (key) | Notes |
|-------|---------------|-------|
| `roles` | `id`, `name` (RoleType), `description`, `is_system` | Six rows, all system |
| `permissions` | `id`, `name` (unique, `resource:action`), `resource`, `action`, `description` | Mirror of the catalog (75 rows) |
| `role_permissions` | `role_id`, `permission_id` | Mirror of the matrix |
| `employee_roles` | `employee_id`, `role_id` | Employee → roles (many-to-many) |
| `employee_permissions` | `employee_id`, `permission_id`, `granted_by`, `reason` | Custom grants (V11) |
| `employee_data_scopes` | `employee_id`, `scope_type`, `scope_value`, `effect`, `description` | Data scopes |
| `resource_acl` | `resource_type`, `resource_id`, `subject_type`, `subject_id`, `access` (`READ`/`WRITE`/`ADMIN`), `reason`, `granted_by` | Per-record grants |

---

## 12. Known limitations

| # | Limitation | Impact |
|---|-----------|--------|
| 1 | Record ACLs extend `GET`/`PUT /{id}` only, for six resource types | Lists do not include ACL-granted records outside the employee's permissions; delete is never ACL-granted; motorcycles and tasks are not ACL resources |
| 2 | Roles are a fixed enum | A new role needs a code change (`RoleType`, `RolePermissions`) |
| 3 | An employee with no role has no permissions | Such an employee can still sign in and use the self-service endpoints, but no business endpoint (previously, `isAuthenticated()` reads were open to them) |
| 4 | Scope lookups run per request | Up to three small queries per HTTP request for non-SUPER_ADMIN employees, cached in a request attribute |
| 5 | Department names are free text | DEPARTMENT scope values must match `Employee.department` (case-insensitive, trimmed); a typo restricts to nothing visible |
| 6 | Files are gated by `files:*` only | `GET /files/{id}` and its metadata are not checked against the record the file belongs to (tracked separately) |

Token revocation is no longer a limitation: a deactivated employee's tokens are refused on the next request, and password changes revoke existing tokens (see [Authentication: token revocation](../auth/README.md#token-revocation)). Authorities are rebuilt per request, so role and grant changes apply immediately.

---

## 13. Code map

| Area | Location |
|------|----------|
| Security config & URL rules | `config/SecurityConfig.java` |
| JWT filter, token provider, principal | `security/JwtAuthenticationFilter.java`, `JwtTokenProvider.java`, `EmployeeUserDetails.java`, `EmployeeUserDetailsService.java` |
| Permission catalog, constants, matrix | `enums/rbac/PermissionCode.java`, `security/Perm.java`, `security/RolePermissions.java` |
| 401 / 403 / 422 bodies | `security/CustomAuthenticationEntryPoint.java`, `CustomAccessDeniedHandler.java`, `exception/ForbiddenException.java`, `exception/InvalidRequestException.java`, `GlobalExceptionHandler` |
| Current-user helper | `security/CurrentEmployee.java` |
| Record ACL in `@PreAuthorize` | `security/RecordAccess.java` (bean `recordAccess`) → `service/AuthorizationService.java` (+ `impl/AuthorizationServiceImpl`) |
| Administration guards | `service/rbac/RbacAdministrationGuard.java`; employee-account guard in `service/impl/EmployeeServiceImpl` |
| Catalog sync | `service/rbac/RbacCatalogSyncService.java` (+ `impl/rbac/RbacCatalogSyncServiceImpl`) |
| Data-scope enforcement | `service/rbac/DataScopeFilter.java`, `ScopeContext.java`, `LocationScope.java`, `DepartmentScope.java` (+ `impl/rbac/DataScopeFilterImpl`), `utils/ScopeSpecifications.java`; applied in every business service |
| Dashboard cache eviction | `config/DashboardCacheEvictionAspect.java` (business writes and every write in `service.impl.rbac`) |
| RBAC services | `service/rbac/*Service.java`, `service/impl/rbac/*ServiceImpl.java` |
| UI action hints | `service/AllowedActionsService.java` (+ impl) |
| Controllers | `controller/rbac/RoleController`, `PermissionController`, `EmployeeRoleController`, `EmployeePermissionController`, `DataScopeController`, `ResourceACLController` |
| Entities & repositories | `entity/rbac/*`, `repository/rbac/*` |
| Enums | `enums/rbac/RoleType`, `PermissionCode`, `ResourceType`, `SubjectType`, `AccessLevel`, `ScopeType`, `ScopeEffect` |
| Migrations | `db/migration/V4` (tables), `V5` (original seed), `V7`, `V8` (role assignment, super admin), `V11` (custom grants) |
| Tests | `EndpointAccessMatrixTest` (+ `src/test/resources/rbac/endpoint-roles-baseline.csv`), `RolePermissionsTest`, `RbacAdministrationGuardTest`, `RbacCatalogSyncServiceImplTest`, `RoleServiceImplTest`, `PermissionServiceImplTest`, `EmployeePermissionServiceImplTest`, `DataScopeServiceImplTest`, `ResourceACLServiceImplTest`, `EmployeeServiceImplTest`, `AuthorizationFixesTest`, `DataScopeFilterImplTest`, `DataScopeEnforcementTest`, `DataScopeEverywhereTest`, `ScopeSpecificationsJpaTest`, `TokenAndAuthorityTest`, `CurrentEmployeeTest`, `AllowedActionsServiceImplTest` |

Related: [Authentication](../auth/README.md) · [Business rules](../BUSINESS_LOGIC.md) · [Frontend plan](../FRONTEND_IMPLEMENTATION_PLAN.md)
