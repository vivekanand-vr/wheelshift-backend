# Role-Based Access Control (RBAC)

**Last updated:** December 5, 2026 · **Applies to:** `master` (Flyway V1–V27)

This is the single reference for how access control works in WheelShift: what is enforced today, the building blocks (roles, permissions, custom permissions, data scopes, resource ACLs), the helper services you can call, the admin API, and how to secure data in new code. It replaces the former `RBAC_COMPLETE_GUIDE`, `RBAC_USAGE_GUIDE`, `RBAC_IMPLEMENTATION_SUMMARY` and `RBAC_HELPER_METHODS` documents.

---

## Contents

1. [The short version](#1-the-short-version)
2. [How a request is authorized](#2-how-a-request-is-authorized)
3. [Building blocks](#3-building-blocks)
4. [Roles and seeded permissions](#4-roles-and-seeded-permissions)
5. [Who can call what (endpoint roles)](#5-who-can-call-what-endpoint-roles)
6. [Data scopes by module](#6-data-scopes-by-module)
7. [Helper services and methods](#7-helper-services-and-methods)
8. [Securing data in new code](#8-securing-data-in-new-code)
9. [Administration API](#9-administration-api)
10. [Data model](#10-data-model)
11. [Known limitations](#11-known-limitations)
12. [Code map](#12-code-map)

---

## 1. The short version

| Layer | Enforced today? | Where |
|-------|:---------------:|-------|
| Authentication (JWT) | ✅ | `JwtAuthenticationFilter` — every endpoint except `/auth/**`, Swagger/OpenAPI, `/actuator/health`, `GET /files/public/**` (signed URLs) |
| URL rules for RBAC admin | ✅ | `SecurityConfig` — `/rbac/roles/**`, `/rbac/permissions/**`, `/rbac/acl/**`, role and scope writes require SA/AD |
| **Role checks per endpoint** | ✅ | `@PreAuthorize("hasAnyRole(...)")` on every controller method |
| **Record ACLs** (per-record grants) | ✅ | `@recordAccess.canRead/canWrite(...)` OR-ed onto the role check of `GET`/`PUT /{id}` for cars, clients, inquiries, reservations, sales, transactions; a READ grant also overrides data scopes for that record |
| **Data scopes** — LOCATION | ✅ | Every module tied to a vehicle or location: cars, motorcycles, storage locations, inspections, inquiries, sales, reservations, financial transactions, events (lists, searches, statistics and totals, by-id reads, writes) — Section 6 |
| **Data scopes** — ASSIGNMENT | ✅ | Owned records: inquiries, tasks, sales, events; clients and reservations through "my clients" — Section 6 |
| **Data scopes** — DEPARTMENT | ✅ | The same owned records by the owner's department, plus the employee directory — Section 6 |
| Data scopes — dashboards | ✅ | All five role dashboards and `/dashboard/me` build every widget with the rules above; cached per employee |
| Ownership (self-or-admin) | ✅ | Notifications, notification preferences, own profile/password (`CurrentEmployee.assertSelfOrAdmin`) |
| Business guards | ✅ | Services (e.g. can't delete the last SUPER_ADMIN, can't change your own status) |
| Permissions (`cars:write` …) | ⚠️ | Loaded as Spring authorities (role **and** custom permissions) and returned by `/auth/me`; usable with `hasAuthority()`, but **no endpoint is gated on them** |

> **In practice:** what a user may do is decided by their **role** on each endpoint (Section 5), widened by **record ACL grants** and narrowed by **data scopes** where they are configured (Sections 2, 6 and 8). Scopes apply in every business module, including statistics, totals and dashboards; remaining gaps are in Section 11.

---

## 2. How a request is authorized

![RBAC authorization flow](../images/rbac-authorization.png)

1. **Authenticate.** `JwtAuthenticationFilter` validates `Authorization: Bearer <jwt>`, loads the employee by the ID in the token and builds `EmployeeUserDetails` with authorities `ROLE_<ROLE>` plus the permission names of their roles **and** their custom permissions. (The SSE stream `GET /notifications/stream/me` may instead use a one-time `?ticket=`.) No token → **401 `AUTHENTICATION_REQUIRED`**; expired → **`TOKEN_EXPIRED`**; malformed or wrongly signed → **`INVALID_TOKEN`**.
2. **URL rules.** `SecurityConfig` checks the path patterns listed above; anything else just needs authentication.
3. **Method security.** `@PreAuthorize` on the controller method checks roles (`hasAnyRole`), optionally OR-ed with a record ACL grant (`@recordAccess`). Failure → **403 `ACCESS_DENIED`**.
4. **Ownership.** Personal endpoints call `CurrentEmployee.assertSelfOrAdmin(...)`; non-owners get 403 (`NOT_NOTIFICATION_RECIPIENT` for someone else's notification).
5. **Data scope.** The service asks `DataScopeFilter.restriction()` for the employee's restriction (resolved once per HTTP request). Lists, searches, counts and totals run as restricted queries; by-id reads, updates, deletes and creates on a vehicle are checked against the record. Outside the scope → **403 `DATA_SCOPE_DENIED`**, unless a record ACL grants READ (Section 6).
6. **Business rules** in the service (409 with a specific `code`).

The frontend reads the same picture from `GET /auth/me` (`roles`, effective `permissions`, `dataScopes`) and from `allowedActions` on detail responses. That is UI gating only; the server always re-checks.

**SUPER_ADMIN** is listed in every `@PreAuthorize`, passes every ACL check and is never restricted by data scopes.

---

## 3. Building blocks

| Concept | What it is | Values / format |
|---------|-----------|-----------------|
| **Role** | Fixed set of six job roles; an employee can hold several | `SUPER_ADMIN`, `ADMIN`, `SALES`, `INSPECTOR`, `FINANCE`, `STORE_MANAGER` (`RoleType` enum — roles cannot be invented; all six are seeded as system roles) |
| **Permission** | Named capability `resource:action`, attached to roles | 48 seeded (Section 4); new ones can be created by SA |
| **Custom employee permission** | A permission granted to one employee directly, with an optional reason | Adds to the role permissions in the *effective* set |
| **Data scope** | Restriction of which records an employee should see | `scopeType` `LOCATION` · `DEPARTMENT` · `ASSIGNMENT`; `scopeValue` e.g. a location ID or department name; `effect` `INCLUDE` · `EXCLUDE` |
| **Resource ACL** | Per-record grant | `resourceType` `CAR` · `CLIENT` · `INQUIRY` · `RESERVATION` · `SALE` · `TRANSACTION`; `subjectType` `EMPLOYEE` · `ROLE` + `subjectId`; `access` `READ` · `WRITE` · `ADMIN` |

**Effective permissions** = permissions of all the employee's roles ∪ their custom permissions. This is what `GET /auth/me` returns, what `PermissionService.hasPermission` checks, and what Spring's `hasAuthority(...)` sees (custom permissions are loaded as authorities when the principal is built).

**How scopes and ACLs behave**

| Rule | Detail |
|------|--------|
| No scope = unrestricted | For each scope type, an employee with no INCLUDE entries is not limited by it |
| INCLUDE limits, EXCLUDE removes | INCLUDE values restrict to those; EXCLUDE values are always hidden, and win over INCLUDE |
| LOCATION values | Storage-location IDs (as strings). A vehicle without a location is hidden when any INCLUDE exists, but visible under EXCLUDE-only scopes. Unparseable INCLUDE values fail closed (restrict to nothing) |
| ASSIGNMENT | Any INCLUDE entry (convention: `scopeValue` = `OWN`) limits owned records (inquiries, tasks, sales, events) to the employee's own, and clients and reservations to "my clients" (Section 6) |
| DEPARTMENT values | Department names, compared case-insensitively with surrounding spaces ignored (`Employee.department` is free text). Limits owned records to owners in those departments. EXCLUDE wins; a record with no owner, or an owner without a department, passes only when there are no INCLUDE entries |
| Combining | All restrictions that apply to a module are combined with AND (e.g. a sale must pass LOCATION **and** ASSIGNMENT **and** DEPARTMENT) |
| ACL grant overrides a scope | A READ (or higher) grant on a specific record lets that employee see it even outside their scope, for `CAR`, `CLIENT`, `INQUIRY`, `RESERVATION`, `SALE`, `TRANSACTION` records |
| ACL levels | `READ < WRITE < ADMIN`; a higher grant satisfies lower requirements. READ allows `GET /{id}`, WRITE and ADMIN allow `PUT /{id}`; delete stays role-only |
| Not ACL resources | Motorcycles and tasks are not ACL resource types (no per-record exception) |

---

## 4. Roles and seeded permissions

Seeded by `V5__Seed_RBAC_Data.sql`.

| Role | Permissions |
|------|-------------|
| **SUPER_ADMIN** | All 48 |
| **ADMIN** | `cars:read/write/delete/manage`, `car_models:read/write`, `inspections:read/write`, `clients:read/write`, `inquiries:read/write/assign/delete`, `reservations:read/write/convert/delete`, `sales:read/write/delete`, `transactions:read/write`, `storage:read/write/manage`, `employees:read/write/manage`, `tasks:read/write/assign/delete`, `events:read/write/delete`, `reports:view/export`, `settings:read`, `acl:read` |
| **SALES** | `cars:read`, `clients:read/write`, `inquiries:read/write`, `reservations:read/write/convert`, `sales:read/write`, `tasks:read/write`, `events:read/write`, `reports:view` |
| **INSPECTOR** | `cars:read`, `inspections:read/write`, `tasks:read/write`, `events:read` |
| **FINANCE** | `cars:read`, `sales:read`, `transactions:read/write`, `reports:view/export`, `events:read` |
| **STORE_MANAGER** | `cars:read/write`, `storage:read/write/manage`, `tasks:read/write`, `events:read/write`, `reports:view` |

All 48 permission names: `acl:manage acl:read audit:read car_models:delete car_models:read car_models:write cars:delete cars:manage cars:read cars:write clients:delete clients:read clients:write employees:delete employees:manage employees:read employees:write events:delete events:read events:write inquiries:assign inquiries:delete inquiries:read inquiries:write inspections:delete inspections:read inspections:write reports:export reports:view reservations:convert reservations:delete reservations:read reservations:write sales:delete sales:read sales:write settings:manage settings:read storage:manage storage:read storage:write tasks:assign tasks:delete tasks:read tasks:write transactions:delete transactions:read transactions:write`. Resource names are plural (`cars`, not `car`).

### Seed accounts (development)

All use the password `admin123` (V2, V7, V8). Change them before any shared deployment.

| Email | Role |
|-------|------|
| `superadmin@wheelshift.com` (employee 100) | SUPER_ADMIN |
| `admin@wheelshift.com` | ADMIN |
| `sales.manager@wheelshift.com` | SALES |
| `inspector@wheelshift.com` | INSPECTOR |
| `finance@wheelshift.com` | FINANCE |
| `store@wheelshift.com` | STORE_MANAGER |

---

## 5. Who can call what (endpoint roles)

This is the access control that is actually enforced. SA = SUPER_ADMIN, AD = ADMIN, SL = SALES, IN = INSPECTOR, FI = FINANCE, SM = STORE_MANAGER, Auth = any signed-in employee. The per-endpoint list is generated in [Frontend plan, Appendix B](../FRONTEND_IMPLEMENTATION_PLAN.md#appendix-b--endpoint-index).

| Module | Read | Create / update | Delete | Special actions |
|--------|------|-----------------|--------|-----------------|
| Cars & motorcycles | Auth | SA, AD, SM | SA, AD | move/status SA, AD, SM · statistics SA, AD, SM · inventory value SA, AD |
| Models | Auth | SA, AD | SA, AD | — |
| Storage locations | Auth | create SA, AD · update SA, AD, SM | SA, AD | — |
| Inspections | Auth | create SA, AD, IN, SM · update SA, AD, IN | SA, AD | — |
| Clients | Auth | SA, AD, SL | SA, AD | status SA, AD, SL · statistics SA, AD |
| Employees | detail Auth · list/search SA, AD · lookup Auth | SA, AD | SA, AD | status, performance SA, AD |
| Inquiries | SA, AD, SL, SM | SA, AD, SL | SA, AD | assign, status, convert SA, AD, SL |
| Reservations | SA, AD, SL, FI | SA, AD, SL | — | cancel, convert-to-sale SA, AD, SL · deposit SA, AD, SL, FI |
| Sales | SA, AD, SL, FI | create SA, AD, SL · update SA, AD | SA | revenue/commission totals SA, AD, FI |
| Financial transactions | SA, AD, FI | create SA, AD, FI · update SA, FI | SA | — |
| Tasks | Auth | Auth | SA, AD, SM | assign, statistics SA, AD, SM |
| Events | Auth | SA, AD, SM, SL | SA, AD, SM, SL | — |
| Files | Auth (signed public URLs: none) | upload Auth | soft/hard SA, AD | archive/restore SA, AD, SM · stats/cleanup SA, AD |
| Notifications | own (`/me`) · others SA, AD | events/jobs SA, AD | — | stream: own only |
| Notification preferences | own · all SA, AD | own | own or SA, AD | — |
| Notification templates | SA, AD | SA, AD | SA | — |
| Dashboards | own role's dashboard (+ AD, SA all) | — | — | — |
| Audit logs | SA, AD | — | — | — |
| Lead scoring | SA, AD, SL, SM | — | — | — |
| RBAC admin | SA, AD | roles/permissions SA · scopes/ACL/role assignment SA, AD · custom permissions SA | as create | — |

---

## 6. Data scopes by module

`SUPER_ADMIN` and calls without an authenticated employee (schedulers, internal calls) are never restricted. For everyone else, each module applies the scope types below; a module ignores a scope type marked "–". All restrictions that apply are combined with AND.

| Module | LOCATION | ASSIGNMENT | DEPARTMENT |
|---|---|---|---|
| Cars, motorcycles (+ inventory statistics, motorcycle counts/value/average price) | vehicle's storage location | – | – |
| Storage locations (list, available list, detail, update, delete, capacity, vehicles at location) | the location itself | – | – |
| Car & motorcycle inspections (all lists, by vehicle, latest, create on a vehicle) | inspected vehicle's location | – | – |
| Inquiries (+ statistics) | vehicle's location; inquiries with no vehicle are not location-bound | assigned employee = me | assigned employee's department |
| Tasks (+ statistics, board) | – (no vehicle) | assignee = me | assignee's department |
| Sales (+ total revenue/commission) | vehicle's location | selling employee = me | selling employee's department |
| Reservations (+ expiring list) | vehicle's location | the reservation's client is one of "my clients" | client is one of my department's clients |
| Clients (+ lookup, top buyers, statistics) | – (clients can buy at any branch) | "my clients": a client with an inquiry assigned to me or a sale by me, plus clients with no inquiry and no sale yet (new/unclaimed) | same, with owners in my departments |
| Financial transactions (+ search, by type/date, totals, financial summary incl. sales by payment method) | vehicle's location; rows with no vehicle are not location-bound | – | – |
| Events | linked vehicle's location; events with no vehicle are not location-bound | events I attend | events with an attendee in my departments |
| Employees directory (list, search, by role, active, lookup, by id, performance) | – | – | employee's department; you always see yourself |
| Dashboards (all five + `/dashboard/me`) | every widget uses the rules above | personal widgets already count only your own records | as above |

Other rules:

- **By id.** Reading, updating or deleting a single record outside the scope → **403 `DATA_SCOPE_DENIED`**. An ACL READ grant on that record overrides it for `CAR`, `CLIENT`, `INQUIRY`, `RESERVATION`, `SALE` and `TRANSACTION`.
- **Creates.** Creating a sale or reservation, or an inspection or ledger row on a vehicle, outside the scope is also denied (403 `DATA_SCOPE_DENIED`). Creating or moving a car/motorcycle into a location outside the scope is denied.
- **Vehicles without a location** are hidden under a LOCATION INCLUDE but visible under EXCLUDE-only scopes. Unparseable LOCATION INCLUDE values fail closed.
- **Uniqueness checks** (`existsByVin` and similar) are deliberately not scoped, so a duplicate VIN is still reported even when the other vehicle is outside the scope.
- **Lists stay correct.** Scopes are applied inside the query (JPA specifications), so paging, `totalElements`, counts and sums only include visible records.
- **Dashboards** are cached per employee and cleared after any business write and after every scope, role, permission or ACL change (`DashboardCacheEvictionAspect`).

Tests: `ScopeSpecificationsJpaTest` runs the specifications against an in-memory H2 database; `DataScopeEverywhereTest`, `DataScopeEnforcementTest` and `DataScopeFilterImplTest` cover the guards.

---

## 7. Helper services and methods

All take an `employeeId`. Use `CurrentEmployee.requireId()` for the signed-in employee.

### 7.1 `CurrentEmployee` (`security/CurrentEmployee`) — static, used in production code

| Method | Returns | Notes |
|--------|---------|-------|
| `get()` | `Optional<EmployeeUserDetails>` | Empty when unauthenticated |
| `require()` / `requireId()` | principal / its ID | Throws `SessionExpiredException` → 401 |
| `isAdmin()` | `boolean` | SUPER_ADMIN or ADMIN |
| `assertSelfOrAdmin(boolean targetIsEmployee, Long targetId)` | — | Throws `AccessDeniedException` → 403 unless admin or the target is this employee |

### 7.2 `AuthorizationService` (`service/AuthorizationService`, bean `authorizationServiceImpl`)

| Method | Logic |
|--------|-------|
| `hasPermission(id, "cars:write")` | SUPER_ADMIN → true; else effective permissions (roles + custom) |
| `hasRole(id, role)` / `hasAnyRole(id, roles...)` | From the employee's roles |
| `isSuperAdmin(id)` / `isAdmin(id)` | — |
| `hasLocationAccess(id, locationId)` | SUPER_ADMIN → true; an EXCLUDE entry for the value → false; **no INCLUDE entries → true**; else the value must be among the INCLUDE entries |
| `hasDepartmentAccess(id, department)` | Same rules, for DEPARTMENT scopes |
| `hasResourceAccess(id, type, resourceId, minAccess)` | SUPER_ADMIN → true; else an ACL for the employee or one of their roles with `access ≥ minAccess` |
| `canAccessCar(id, carId, op)` · `canAccessInquiry` · `canAccessReservation` · `canAccessTransaction` | SUPER_ADMIN → true; else **ACL grant OR permission** `cars:<op>` / `inquiries:<op>` / `reservations:<op>` / `transactions:<op>`. `write`/`delete` (and `assign`, `convert`) need ACL `WRITE`, others `READ` |

### 7.3 `AuthorizationHelperService` (`service/rbac/AuthorizationHelperService`)

Convenience layer over the above.

| Group | Methods |
|-------|---------|
| Permissions | `hasPermission`, `hasAnyPermission`, `hasAllPermissions`, `getEmployeePermissions` (effective set) |
| Roles | `hasRole`, `hasAnyRole`, `hasAllRoles`, `isSuperAdmin`, `isAdmin`, `getEmployeeRoles` |
| Records | `canAccessResource(id, type, resourceId, minAccess)` (= ACL check), `canReadResource` (ACL READ **or** `<resource>:read`), `canWriteResource` (ACL WRITE **or** `:write`), `canDeleteResource` (ACL ADMIN **or** `:delete`), `hasResourceACL` |
| Scopes | `hasLocationAccess`, `hasDepartmentAccess`, `hasAssignmentAccess` (inquiry → assigned employee, sale → handling employee; other types false), `getLocationScopes`, `getDepartmentScopes`, `hasDataScopes(id, scopeType)` |

Permission names come from `ResourceType.permission(action)` (`CAR` → `cars:write`, `INQUIRY` → `inquiries:read`), matching the seeded plural names.

### 7.4 `DataScopeFilter` (`service/rbac/DataScopeFilter`) — what services call

| Method | Returns / does |
|--------|----------------|
| `restriction()` | `Optional<ScopeContext>` with every restriction of the current employee (location, assignee, departments); empty = unrestricted. Resolved once per HTTP request and cached in a request attribute |
| `check(predicate, resourceType, resourceId)` | For restricted employees, evaluates `predicate` against the `ScopeContext`; if false, throws 403 `DATA_SCOPE_DENIED` unless an ACL grants READ on the record (`null` type skips the ACL exception) |
| `departmentRestriction()` | `Optional<DepartmentScope>`; empty when the employee has no DEPARTMENT scopes |
| `locationRestriction()` | `Optional<LocationScope>` for the current employee; empty = unrestricted (SUPER_ADMIN, unauthenticated/internal calls, or no LOCATION scopes) |
| `assignmentRestriction()` | `Optional<Long>` — the current employee's ID when they have an ASSIGNMENT scope, else empty |
| `assertLocationAllowed(locationId, resourceType, resourceId)` | Throws 403 `DATA_SCOPE_DENIED` unless the location is in scope or an ACL grants READ (pass `null`, `null` to skip the ACL exception) |
| `assertAssignedToCurrentEmployee(assigneeId, resourceType, resourceId)` | Same for assignment |

Helpers:

- `ScopeContext` (record) — in-memory checks for loaded records: `allowsLocation(locationId)`, `allowsVehicle(car, motorcycle)` (no vehicle → allowed), `allowsOwner(employee)` (ASSIGNMENT + DEPARTMENT); `restrictsLocation()`, `restrictsOwner()`.
- `DepartmentScope` (record) — `allows(department)`, case-insensitive; `LocationScope.allows(locationId)`.
- `ScopeSpecifications` (`utils/`) — JPA specification builders, each match-all when its part of the scope does not restrict: `vehicles`, `storageLocations`, `vehicleLocation(scope, carAttr, motorcycleAttr)`, `owner(scope, attr)`, `attendee`, `employeeDirectory(scope, self)`, `clients`, `clientRelation(scope, root -> clientId)`, `all()`; older `locationScope(scope)` and `assignedTo(attr, employeeId)` remain. `RecordAccess` (bean `recordAccess`) exposes `canRead(type, id)` / `canWrite(type, id)` for `@PreAuthorize`.

### 7.5 Domain services

| Service | Useful methods |
|---------|----------------|
| `PermissionService` | `hasPermission(id, name)`, `getEmployeePermissions(id)` (effective), CRUD, `getPermissionsByRoleId`, `getPermissionsByEmployeeId` |
| `RoleService` | CRUD (system roles protected), `assignRoleToEmployee`, `removeRoleFromEmployee`, `addPermissionToRole`, `removePermissionFromRole`, `getRolesByEmployeeId` |
| `EmployeePermissionService` | `assignPermissionToEmployee(id, {permissionId, reason}, grantedBy)`, `removePermissionFromEmployee`, `removeAllCustomPermissions`, `getEmployeeCustomPermissions`, `getEmployeeCustomPermissionNames`, `hasCustomPermission` |
| `DataScopeService` | `addScopeToEmployee`, `updateScope`, `removeScopeFromEmployee`, `getScopesByEmployeeId`, `getScopesByEmployeeIdAndType`, `hasScope` (INCLUDE only), `getScopeValues(id, type, effect)`, `getLocationScopes`, `getDepartmentScopes` (INCLUDE values) |
| `ResourceACLService` | `addACL(type, resourceId, {subjectType, subjectId, access, reason}, grantedBy)`, `removeACL`, `removeAllACLForResource`, `getACLByResource`, `hasACLAccess(type, resourceId, employeeId, minAccess)` |

All RBAC writes are audited at **CRITICAL** level. Adding a data scope also sends a `DATA_SCOPE_CHANGED` notification to the employee.

---

## 8. Securing data in new code

### 8.1 Always (the pattern used across the codebase)

```java
@PutMapping("/{id}/status")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','STORE_MANAGER')")   // 1. role gate on every endpoint
public ResponseEntity<ApiResponse<Void>> updateStatus(@PathVariable Long id,
        @Valid @RequestBody StatusUpdateRequest<CarStatus> body) {     // 2. validated JSON body
    carService.updateCarStatus(id, body.getStatus());                 // 3. scope guard + business rules + audit in the service
    return ResponseEntity.ok(ApiResponse.<Void>success("Car status updated", null));
}
```

Checklist:
- Every new controller method has `@PreAuthorize` (`isAuthenticated()` at minimum). Add the path to `SecurityConfig` only if it must be public.
- Personal data: derive the employee from the token (`CurrentEmployee.requireId()`) or call `assertSelfOrAdmin(...)`; never trust an ID from the request alone.
- Return DTOs, never entities; lookup endpoints (`/employees/lookup`) deliberately omit contact data.
- Files: hand out signed `*Url` values only; never make `/files/{id}` public.
- Log writes through `AuditService` (CRITICAL for security- and money-related changes).
- Mirror the role rules in `AllowedActionsService` so the UI shows the right buttons.

### 8.2 Per-record ACL exceptions on a controller

Allow a record-level grant to widen access to one record (cars, clients, inquiries, reservations, sales, transactions only):

```java
@PreAuthorize("(hasAnyRole('SUPER_ADMIN','ADMIN','STORE_MANAGER')) or @recordAccess.canWrite('CAR', #id)")
@PutMapping("/{id}")
public ResponseEntity<ApiResponse<CarResponse>> updateCar(@PathVariable Long id, ...) { ... }
```

The parameter must be named `id` (or change `#id`). `@recordAccess` returns `true` for SUPER_ADMIN, and for an employee (or one of their roles) with an ACL of the required level or higher on that record. For service-level checks use `AuthorizationService.canAccessCar/Inquiry/Reservation/Transaction(employeeId, id, "read"|"write"|…)`, which allow an ACL grant **or** the matching permission.

### 8.3 Applying data scopes to a new query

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

When the rule cannot be checked in memory (e.g. "is this client one of my clients"), pass a predicate that runs `repository.exists(byId.and(spec(scope)))`. Conventions: the repository must extend `JpaSpecificationExecutor`; keep the original query for unrestricted employees (most callers); apply the same specification to counts, sums and any dashboard widget built from the same data, or totals leak scoped-out records; do not scope uniqueness checks such as `existsByVin`. Add the module to the table in Section 6.

### 8.4 Permission-based gating (when you need it)

Role and custom permissions are Spring authorities, so `hasAuthority` works:

```java
@PreAuthorize("hasAuthority('reports:export')")
```

Remember the seeded roles carry specific permission sets (Section 4) and endpoints are not gated on permissions today, so introduce permission gates deliberately.

---

## 9. Administration API

All under `/api/v1`, all responses use the `ApiResponse` envelope; creates return 201, deletes 200.

| Purpose | Method & path | Body | Roles |
|---------|---------------|------|-------|
| List / get roles | `GET /rbac/roles`, `/rbac/roles/{roleId}`, `/rbac/roles/name/{name}` | — | SA, AD |
| Create / update / delete role | `POST /rbac/roles`, `PUT/DELETE /rbac/roles/{roleId}` | `{name: RoleType, description, isSystem}` | SA (system roles: 409 `SYSTEM_ROLE_MODIFY` / `SYSTEM_ROLE_DELETE`; in use: `ROLE_HAS_EMPLOYEES`) |
| Add / remove permission on role | `POST/DELETE /rbac/roles/{roleId}/permissions/{permissionId}` | — | SA |
| List / get permissions | `GET /rbac/permissions`, `/{id}`, `/name/{name}`, `/role/{roleId}`, `/employee/{employeeId}` (effective) | — | SA, AD |
| Create / update / delete permission | `POST /rbac/permissions`, `PUT/DELETE /rbac/permissions/{id}` | `{resource, action, description}` | SA (in use: `PERMISSION_HAS_ROLES`) |
| Employee roles | `GET /rbac/employees/{employeeId}/roles`, `POST/DELETE /rbac/employees/{employeeId}/roles/{roleId}` | — | SA, AD |
| Custom permissions | `GET /rbac/employee-permissions/employees/{employeeId}`, `/permission-names`, `GET /rbac/employee-permissions/{id}` | — | SA, AD |
| | `POST /rbac/employee-permissions/employees/{employeeId}` | `{permissionId, reason}` | SA |
| | `DELETE /rbac/employee-permissions/employees/{employeeId}/permissions/{permissionId}`, `DELETE /rbac/employee-permissions/employees/{employeeId}` (all) | — | SA |
| Data scopes | `GET/POST /rbac/employees/{employeeId}/scopes` | `{scopeType, scopeValue, effect, description}` | SA, AD |
| | `GET/PUT/DELETE /rbac/employees/scopes/{scopeId}` | same | SA, AD |
| Resource ACLs | `GET/POST /rbac/acl/{resourceType}/{resourceId}` | `{subjectType, subjectId, access, reason}` | SA, AD |
| | `DELETE /rbac/acl/{aclId}` | — | SA, AD |
| | `DELETE /rbac/acl/{resourceType}/{resourceId}` (all for a record) | — | SA |
| Session view | `GET /auth/me` | — | the employee |

Example — give a sales employee read access to one car and limit them to location 3:

```bash
TOKEN=...   # SUPER_ADMIN or ADMIN
curl -X POST localhost:8080/api/v1/rbac/acl/CAR/42 -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"subjectType":"EMPLOYEE","subjectId":2,"access":"READ","reason":"Handling trade-in"}'

curl -X POST localhost:8080/api/v1/rbac/employees/2/scopes -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"scopeType":"LOCATION","scopeValue":"3","effect":"INCLUDE","description":"Main yard only"}'
```

The employee can then open car 42 (even if it is outside their scope), and everything tied to a vehicle or location (cars, motorcycles, locations, inspections, inquiries, sales, reservations, ledger rows, events, dashboards) is limited to location 3 (Section 6). `scopeValue` for LOCATION is the storage-location ID.

---

## 10. Data model

| Table | Columns (key) | Notes |
|-------|---------------|-------|
| `roles` | `id`, `name` (RoleType), `description`, `is_system` | Six rows, all system |
| `permissions` | `id`, `name` (unique, `resource:action`), `resource`, `action`, `description` | 48 seeded |
| `role_permissions` | `role_id`, `permission_id` | Role → permissions |
| `employee_roles` | `employee_id`, `role_id` | Employee → roles (many-to-many) |
| `employee_permissions` | `employee_id`, `permission_id`, `granted_by`, `reason` | Custom grants (V11) |
| `employee_data_scopes` | `employee_id`, `scope_type`, `scope_value`, `effect`, `description` | Data scopes |
| `resource_acl` | `resource_type`, `resource_id`, `subject_type`, `subject_id`, `access` (`ENUM('READ','WRITE','ADMIN')`), `reason`, `granted_by` | Per-record grants |

Tables come from V4 (RBAC), V5 (seed), V7/V8 (role assignment, super admin) and V11 (custom permissions).

---

## 11. Known limitations

| # | Limitation | Impact |
|---|-----------|--------|
| 1 | **Security gap:** any ADMIN can assign the `SUPER_ADMIN` role, including to themselves, and can edit their own data scopes | `EmployeeRoleController` and `RoleServiceImpl.assignRoleToEmployee` have no guard against granting SUPER_ADMIN or self-assignment, so an ADMIN can escalate to full, unscoped access |
| 2 | Record ACLs extend `GET`/`PUT /{id}` only, for six resource types | Lists do not include ACL-granted records outside the employee's role; delete is role-only; motorcycles and tasks are not ACL resources |
| 3 | Permissions are not checked by any endpoint | Granting a permission (role or custom) changes `/auth/me` and `hasAuthority`, but not server behaviour |
| 4 | JWTs are not revoked on deactivation, role change or password change | An existing token keeps working until it expires (≤ 24 h); authorities are reloaded per request, so role and permission changes apply immediately, deactivation does not block an existing token |
| 5 | Roles are a fixed enum | New roles need a code change and migration |
| 6 | Scope lookups run per request | Up to three small queries (one per scope type) per HTTP request for non-SUPER_ADMIN employees, cached in a request attribute (none for SUPER_ADMIN) |
| 7 | Department names are free text | DEPARTMENT scope values must match `Employee.department` (case-insensitive, trimmed); a typo restricts to nothing visible |

---

## 12. Code map

| Area | Location |
|------|----------|
| Security config & URL rules | `config/SecurityConfig.java` |
| JWT filter, token provider, principal | `security/JwtAuthenticationFilter.java`, `JwtTokenProvider.java`, `EmployeeUserDetails.java`, `EmployeeUserDetailsService.java` |
| 401 / 403 bodies | `security/CustomAuthenticationEntryPoint.java`, `CustomAccessDeniedHandler.java` |
| Current-user helper | `security/CurrentEmployee.java` |
| Authorization helpers | `service/AuthorizationService.java` (+ `impl/AuthorizationServiceImpl`), `service/rbac/AuthorizationHelperService.java` (+ `impl/rbac/AuthorizationHelperServiceImpl`) |
| Data-scope enforcement | `service/rbac/DataScopeFilter.java`, `ScopeContext.java`, `LocationScope.java`, `DepartmentScope.java` (+ `impl/rbac/DataScopeFilterImpl`), `utils/ScopeSpecifications.java`; applied in every business service: `CarServiceImpl`, `MotorcycleServiceImpl`, `StorageLocationServiceImpl`, `CarInspectionServiceImpl`, `MotorcycleInspectionServiceImpl`, `InquiryServiceImpl`, `TaskServiceImpl`, `SaleServiceImpl`, `ReservationServiceImpl`, `ClientServiceImpl`, `FinancialTransactionServiceImpl`, `EventServiceImpl`, `EmployeeServiceImpl`, `DashboardServiceImpl` |
| Dashboard cache eviction | `config/DashboardCacheEvictionAspect.java` (business writes and every write in `service.impl.rbac`) |
| Record ACL in `@PreAuthorize` | `security/RecordAccess.java` (bean `recordAccess`); `exception/ForbiddenException.java` (403 with a code) |
| RBAC services | `service/rbac/*Service.java`, `service/impl/rbac/*ServiceImpl.java` |
| UI action hints | `service/AllowedActionsService.java` (+ impl) |
| Controllers | `controller/rbac/RoleController`, `PermissionController`, `EmployeeRoleController`, `EmployeePermissionController`, `DataScopeController`, `ResourceACLController` |
| Entities & repositories | `entity/rbac/*`, `repository/rbac/*` |
| Enums | `enums/rbac/RoleType`, `ResourceType`, `SubjectType`, `AccessLevel`, `ScopeType`, `ScopeEffect` |
| Migrations | `db/migration/V4`, `V5`, `V7`, `V8`, `V11` |
| Tests | `RoleServiceImplTest`, `PermissionServiceImplTest`, `DataScopeServiceImplTest`, `ResourceACLServiceImplTest`, `AuthorizationFixesTest`, `DataScopeFilterImplTest`, `DataScopeEnforcementTest`, `DataScopeEverywhereTest`, `ScopeSpecificationsJpaTest`, `TokenAndAuthorityTest`, `AuthServiceImplTest`, `CurrentEmployeeTest`, `AllowedActionsServiceImplTest` |

Related: [Authentication](../auth/README.md) · [Business rules](../BUSINESS_LOGIC.md) · [Frontend plan](../FRONTEND_IMPLEMENTATION_PLAN.md)
