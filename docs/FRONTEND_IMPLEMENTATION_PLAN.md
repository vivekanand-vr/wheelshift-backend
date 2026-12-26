# WheelShift Pro — Frontend Implementation Plan & API Contract

**Status:** v2.3 — December 22, 2026 (vehicle summaries, optional vehicle, combined filters, refresh tokens, push notifications, purchase price for administrators only; before: backend contract finalised on `master`; permission-based authorization with a fixed catalog, RBAC escalation guards; data scopes in every module, repeat reservations, sale delete rule)
**Scope:** the web app. The mobile app is a separate native app that uses the same API; §3.6 and §3.9 mark what only it needs.
**Audience:** frontend developers, with backend developers as reviewers
**Source of truth:** the running API's OpenAPI spec (`/api-docs`, exported to `docs/api/openapi.json`) and this document. Where older docs disagree, the code wins.

The app shell, authentication and API client already exist in the frontend. This plan covers everything built on top of them: the API contract to code against, the order to build modules in, and the business rules each screen must reflect.

---

## Table of Contents

1. [How to Use This Plan](#1-how-to-use-this-plan)
2. [Current State](#2-current-state)
3. [API Contract](#3-api-contract)
4. [Module Build Order](#4-module-build-order)
5. [Role → Navigation Matrix](#5-role--navigation-matrix)
6. [Shared Components](#6-shared-components)
7. [Business Rules the UI Must Reflect](#7-business-rules-the-ui-must-reflect)
8. [Testing Strategy](#8-testing-strategy)
9. [Timeline](#9-timeline)
10. [Definition of Done (per module)](#10-definition-of-done-per-module)
- [Appendix A — Enums](#appendix-a--enums)
- [Appendix B — Endpoint Index](#appendix-b--endpoint-index)
- [Appendix C — Known Backend Limitations](#appendix-c--known-backend-limitations)

---

## 1. How to Use This Plan

1. **Code against the contract in Section 3.** It is stable: the response envelope, pagination, sorting, errors, dates, files and real-time notifications all behave the same way on every endpoint.
2. **Generate types; never hand-write DTOs** (§3.11).
3. **Build modules in the order of Section 4.** Each module reuses the table, form and detail patterns set by the one before it. Each phase lists its screens, endpoints, roles, UI rules and acceptance criteria.
4. **Use `allowedActions` and `/meta/*` to drive UI state** instead of re-implementing backend rules (§3.12, §7).

![System architecture](images/system-architecture.png)

---

## 2. Current State

### 2.1 Backend (complete)

| Area | State |
|------|-------|
| Endpoints | ~308 REST endpoints across 31 controllers under `/api/v1` (Appendix B; the permission each one checks: [rbac/README.md](./rbac/README.md) §5) |
| Auth | Stateless JWT (HS256), `Authorization: Bearer <token>`, 24 h expiry. Refresh tokens for the mobile app (§3.6). Self-service password and profile endpoints. |
| Authorization | Every endpoint checks a permission (`@PreAuthorize("hasAuthority('cars:write')")`; permissions come from the employee's roles plus custom grants — catalog and matrix in [rbac/README.md](./rbac/README.md) §4–5); ownership checks on personal resources; `allowedActions` on detail responses |
| Real-time | SSE at `GET /api/v1/notifications/stream/me` (header auth or one-time ticket), heartbeat every 25 s |
| Files | Upload via `POST /files/upload`. Every `*Url` in responses is a signed, expiring URL that works directly in `<img>`. |
| AI | Similar vehicles and lead scoring; both degrade gracefully (`similaritiesAvailable` / `aiAvailable = false`) |
| Docs | Swagger UI `/swagger-ui.html`, OpenAPI JSON `/api-docs` |
| CORS | Origins from `CORS_ALLOWED_ORIGINS`; `X-Request-Id` and `Content-Disposition` are readable by the browser |

### 2.2 Frontend

Already in place: app shell (layout, sidebar, top bar), login/logout, session hydration from `/auth/me`, API client with token handling, and route guards. **This plan starts after that foundation.** If any of those pieces predates this contract, check it against §3.2 (envelope), §3.6 (session fields) and §3.5 (401/403 handling).

---

## 3. API Contract

### 3.1 Base URL

`{API_BASE}/api/v1/...` — set `API_BASE` from env (`NEXT_PUBLIC_API_BASE_URL` / `VITE_API_BASE_URL`). In development, proxying `/api` through the dev server avoids CORS entirely.

### 3.2 Success envelope (every JSON endpoint)

```json
{
  "success": true,
  "message": "Car created successfully",
  "data": { "...": "..." },
  "timestamp": "2026-12-04T10:15:30Z"
}
```

- `POST` creates return **201** with the resource in `data`.
- Deletes and pure actions return **200** with `data` omitted (`ApiResponse<Void>`). No endpoint returns 204.
- Jackson omits `null` fields, so treat every optional field as `field?: T`.
- File downloads (`GET /files/{id}`, `GET /files/public/{id}`) and the SSE stream are the only non-JSON responses.

### 3.3 Pagination & sorting

Query params: `page` (0-based, default `0`), `size` (default `20`, **max 100**), and `sort=field,asc|desc` (repeatable, e.g. `sort=year,desc&sort=sellingPrice,asc`). Every list endpoint supports all three.

```json
{
  "content": [ ... ],
  "pageNumber": 0,
  "pageSize": 20,
  "totalElements": 134,
  "totalPages": 7,
  "first": true,
  "last": false
}
```

Sort fields are entity property names (`createdAt`, `sellingPrice`, `client.name`). An unknown field returns 400 `INVALID_SORT_FIELD`, so table columns should only offer sorting on fields known to exist. Without `sort`, each endpoint uses a sensible default (usually newest first).

### 3.4 Filtering & search

Each module exposes `GET /{resource}/search` with optional typed filters (e.g. cars: `vin, status, storageLocationId, brand, model, minYear, maxYear, minPrice, maxPrice`; motorcycles: the same plus `searchTerm`). Dates in filters are `yyyy-MM-dd`.

Convention: list screens use **only** `/search` with all filters optional and keep filters in the URL query string. Shortcut endpoints (`/status/{status}`, `/client/{id}`, `/location/{id}`) are for embedded lists on detail pages.

### 3.5 Errors

Errors are **not** enveloped. They use an RFC 7807-style body:

```json
{
  "type": "about:blank",
  "title": "Business Rule Violation",
  "status": 409,
  "detail": "Car with VIN 1HGCM82633A004352 already exists",
  "instance": "/api/v1/cars",
  "code": "DUPLICATE_RESOURCE",
  "timestamp": "2026-12-04T10:15:30Z",
  "errors": [
    { "field": "vinNumber", "message": "VIN number must be exactly 17 characters", "rejectedValue": "123" }
  ]
}
```

| HTTP | Typical `code` | UI behaviour |
|------|----------------|--------------|
| 400 | `MALFORMED_REQUEST`, `INVALID_SORT_FIELD`, bad param | Toast `detail` (usually a client bug, so log it with `X-Request-Id`) |
| 401 | `TOKEN_EXPIRED` (expired token), `INVALID_TOKEN` (malformed or wrongly signed), `AUTHENTICATION_REQUIRED` (no token), `SESSION_EXPIRED` (`/auth/me`), `AUTHENTICATION_FAILED` (login) | Clear session, redirect to `/login?next=…` (on the login form: show "Invalid email or password"). `/auth/validate-session` answers 200 with `{valid:false, errorCode:"TOKEN_EXPIRED"}` instead of a 401. |
| 403 | `ACCESS_DENIED`, `DATA_SCOPE_DENIED` (record outside the employee's data scope; can come from any module's by-id read/update/delete, and from creating a sale, reservation, inspection or ledger row on an out-of-scope vehicle), `NOT_NOTIFICATION_RECIPIENT`, `INSUFFICIENT_PERMISSIONS`, `ACCOUNT_INACTIVE`, `INVALID_FILE_SIGNATURE`; RBAC administration: `SELF_MODIFICATION_FORBIDDEN`, `SUPER_ADMIN_PROTECTED`, `PRIVILEGED_ROLE_FORBIDDEN`, `RBAC_PERMISSION_GRANT_FORBIDDEN`, `PERMISSION_NOT_HELD` | Show no-access state; never log out. `ACCOUNT_INACTIVE` on login: "Account inactive, contact your administrator". |
| 404 | — | Detail pages show a "Not found" empty state |
| 409 | business code (`LAST_SUPER_ADMIN`, `MODEL_HAS_VEHICLES`, `TASK_DONE_CANNOT_DELETE`, `INVALID_CURRENT_PASSWORD`, …) | Toast with friendly copy from a `code → message` map; map `errors[]` to fields if present |
| 422 | `VALIDATION_ERROR` (`@Valid` failure with `errors[]`); unusable value without `errors[]`: `UNKNOWN_PERMISSION`, `INVALID_SCOPE_VALUE`, `SCOPE_TYPE_VALUE_IMMUTABLE`, `ACL_SUBJECT_NOT_FOUND` | Map `errors[].field` onto form fields (`setError`); otherwise show `detail` next to the field that carried the value |
| 500 | — | Generic toast; show `X-Request-Id` (exposed via CORS) for support |

### 3.6 Session (`/auth/me` and login)

`POST /auth/login` (`{email, password}`) and `GET /auth/me` return:

```json
{
  "success": true,
  "data": {
    "employeeId": 12,
    "name": "Priya Nair",
    "email": "priya@wheelshift.com",
    "position": "Sales Executive",
    "status": "ACTIVE",
    "roles": ["SALES"],
    "permissions": ["clients:read", "inquiries:read", "inquiries:write"],
    "dataScopes": [{ "id": 4, "scopeType": "LOCATION", "scopeValue": "3", "effect": "INCLUDE" }],
    "tokenExpiresAt": "2026-12-05T10:15:30Z",
    "accessToken": "eyJ…",
    "tokenType": "Bearer"
  }
}
```

- `permissions` is the **effective** set (the permissions of the employee's roles plus their custom grants) and is exactly what the server checks. Gate menus, routes and buttons on permission codes (e.g. show "Inquiries" when `permissions` contains `inquiries:read`), not on role names, so custom grants work without frontend changes. The catalog and the endpoint → permission table are in [rbac/README.md](./rbac/README.md) §4–5.
- `accessToken`/`tokenType` are only present on login. Use `tokenExpiresAt` for a "session expires in 5 min" warning.
- Self-service: `PUT /auth/me/password {currentPassword, newPassword}` (409 `INVALID_CURRENT_PASSWORD` / `PASSWORD_UNCHANGED`) and `PUT /auth/me/profile {name, phone?, profileImageId?}`, which returns the refreshed session. A password change signs out every other session; use the `accessToken` in the answer from then on.
- **Mobile app only:** `rememberMe: true` on login (and on the password change) also returns `refreshToken` and `refreshTokenExpiresAt` (30 days). When the access token expires, call `POST /auth/refresh {refreshToken}`: it returns a whole new session including the next refresh token. Each token works once, so store the new one before using it, and run one refresh at a time. `401 SESSION_EXPIRED` means: log in again. Keep the token in the Keychain / Keystore. On sign-out call `POST /auth/logout {refreshToken, pushToken}`. A browser should not ask for a refresh token.
- **Purchase price:** `purchasePrice` and `profitMargin` are missing unless `permissions` contains `inventory:value` (administrators). Hide the column, and do not offer to sort by it (`403 PURCHASE_PRICE_RESTRICTED`).
- UI gating is cosmetic: the server enforces every role and ownership rule.

### 3.7 Dates, money, IDs

| Type | Wire format | Frontend handling |
|------|-------------|-------------------|
| `LocalDateTime` | `"2026-12-04T10:15:30Z"` — always UTC with `Z` | Parse as an instant, display in the user's zone. Send back as ISO-8601 with `Z` or an offset (both accepted). |
| `LocalDate` | `"2026-12-04"` | Calendar date; no zone maths |
| `LocalTime` | `"22:00:00"` | e.g. notification quiet hours |
| Money (`BigDecimal`) | JSON number, e.g. `24999.00` | Format with `Intl.NumberFormat`; never sum on the client — use the backend aggregates |
| IDs | numbers; file IDs are UUID strings | — |

### 3.8 Files & images

![Signed file URL flow](images/signed-file-url.png)

1. Upload first: `POST /files/upload` (multipart field `file`) or `/files/upload/batch` → `fileId`.
2. Submit the entity form with the IDs (`primaryImageId`, `galleryImageIds[]`, `documentFileIds[]`, `attachmentFileIds[]` — all arrays where plural).
3. Render with the returned `*Url` fields (`primaryImageUrl`, `galleryImageUrls[]`, …). These are **signed URLs** (`/api/v1/files/public/{id}?exp=…&sig=…`) that need no Authorization header, so use them directly in `<img src>` and links. Each stays valid for at least 2 h and is identical within the hour, so browser caching works. A stale page may get 403 `INVALID_FILE_SIGNATURE`; refetch the record to get fresh URLs.

Pre-validate uploads with `GET /meta/file-types` (allowed extensions, MIME types and `maxSizeBytes` per type).

### 3.9 Real-time notifications (SSE)

![Notification delivery](images/notification-delivery.png)

Two ways to open `GET /api/v1/notifications/stream/me`:

- **With headers** (`@microsoft/fetch-event-source`): send `Authorization: Bearer <token>`.
- **Native `EventSource`**: call `POST /notifications/stream-ticket` → `{ticket, expiresAt}` (single use, 60 s), then `new EventSource('/api/v1/notifications/stream/me?ticket=' + ticket)`. Request a new ticket for every reconnect.

Stream events: `connected` once on subscribe; `notification` with a `NotificationJobMessage` JSON payload (`id` = `jobId`, `eventId, eventType, entityType, entityId, recipientType, recipientId, channel, severity, title, message, payload, occurredAt, createdAt`; no `status`; inbox list items use `NotificationJobResponse`); a `:heartbeat` comment every 25 s (ignored by EventSource listeners). On `notification`, invalidate the unread-count and list queries and toast severity ≥ `WARN`. Reconnect with backoff, and fall back to polling `GET /notifications/me/unread-count` every 60 s after three failures.

**Mobile app:** push notifications through Firebase instead of SSE. Register the phone with `POST /notifications/me/devices {token, platform, deviceName?}` after every sign-in, on app start, after a password change and when Firebase issues a new token; list and remove phones with `GET` / `DELETE /notifications/me/devices[/{id}]`. The message data holds `notificationId, eventType, entityType, entityId, severity`; on open, call `PUT /notifications/{notificationId}/read`, which also marks the inbox item read.

Inbox endpoints (all derive the recipient from the token): `GET /notifications/me` (paged), `/me/unread-count`, `/me/stats`, `PUT /me/read-all`, `PUT /notifications/{id}/read`. Preferences: `GET/PUT /notifications/preferences/me`.

### 3.10 Action endpoints take JSON bodies

| Endpoint | Body |
|----------|------|
| `PUT /{cars,motorcycles,clients,employees,inquiries,tasks}/{id}/status` | `{ "status": "MAINTENANCE" }` |
| `POST /{cars,motorcycles}/{id}/move` | `{ "locationId": 3 }` |
| `PUT /{inquiries,tasks}/{id}/assign` | `{ "employeeId": 7 }` |
| `PUT /reservations/{id}/deposit-status` | `{ "depositPaid": true }` |
| `POST /inquiries/{id}/convert-to-reservation` | `{ "depositAmount": 5000, "expiryDate"?: "…Z", "notes"?: "…" }` (vehicle comes from the inquiry; expiry defaults to 7 days) |
| `POST /reservations/{id}/convert-to-sale` | `{ "employeeId"?: 7, "salePrice"?: 24000, "commissionRate"?: 3, "paymentMethod"?: "CASH" }` (defaults: current user, listed price, 5 %, none) |

The older query-parameter forms still work but are deprecated; do not use them.

### 3.11 Type generation

```bash
npx openapi-typescript http://localhost:8080/api-docs -o src/api/schema.d.ts
# or from the exported file (backend: scripts/export-openapi.sh or mvn -Popenapi -DskipTests verify)
npx openapi-typescript docs/api/openapi.json -o src/api/schema.d.ts
```

Every endpoint has a typed response, including statistics, dashboards and conversions. Run type generation in CI so a breaking backend change fails the build.

### 3.12 Reference data & UI-state helpers

| Need | Endpoint |
|------|----------|
| Dropdown values and labels for every enum | `GET /meta/enums` → `{ "CarStatus": [{ "value": "AVAILABLE", "label": "Available" }], … }` (cacheable 1 h) |
| Upload limits | `GET /meta/file-types` |
| "Assign to…" employee picker (any role) | `GET /employees/lookup?q=&role=&status=ACTIVE` → `{id, name, position, status, roles}` |
| Client picker | `GET /clients/lookup?q=&status=ACTIVE` → `{id, name, email, phone, status}` |
| Which buttons to show on a detail page | `allowedActions: string[]` on `GET /cars/{id}`, `/motorcycles/{id}`, `/inquiries/{id}`, `/reservations/{id}`, `/tasks/{id}`; only `EDIT` on `/clients/{id}`, `/sales/{id}`, `/financial-transactions/{id}` |

`allowedActions` vocabulary: `EDIT`, `MOVE`, `DELETE`, `ASSIGN`, `CANCEL`, `CHANGE_STATUS:<STATUS>`, `CREATE_RESERVATION`, `CREATE_INSPECTION`, `CREATE_INQUIRY`, `CONVERT_TO_RESERVATION`, `CONVERT_TO_SALE`, `SCORE_LEAD`, `MARK_DEPOSIT_PAID`, `MARK_DEPOSIT_UNPAID`. They are computed from the caller's permissions (the same ones the action endpoints check) and the record state. Render exactly these actions and hide the rest. It is absent on list items.

---

## 4. Module Build Order

![Frontend build order](images/frontend-build-order.png)

**Principle:** build what other modules reference before what references it. Roles: **SA** Super Admin · **AD** Admin · **SL** Sales · **IN** Inspector · **FI** Finance · **SM** Store Manager · **Auth** any signed-in user.

### Phase 1 — Reference data (≈ 1 week)

Simple CRUD screens that set up the **list → detail → form** patterns every later module copies.

#### 1a. Storage locations

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| List with capacity bars | `GET /storage-locations` | Auth |
| Detail with vehicle tabs | `GET /storage-locations/{id}`, `/{id}/cars`, `/{id}/motorcycles` (paged, sortable) | Auth |
| Create / delete | `POST /storage-locations`, `DELETE /{id}` | SA, AD |
| Edit | `PUT /storage-locations/{id}` | SA, AD, SM |
| "Available locations" picker | `GET /storage-locations/available`, `/{id}/capacity-check` | Auth |

UI rules: utilisation colours match the scheduler thresholds (≥ 80 % amber, 100 % red). Capacity cannot go below the current vehicle count. Delete is disabled while vehicles are present. Name is unique (409 → field error).

#### 1b. Car & motorcycle models

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Catalog list + search | `GET /car-models`, `/car-models/search` (and motorcycle equivalents) | Auth |
| Cascading make → model → variant | `/makes`, `/models?make=`, `/variants?make=&model=` | Auth |
| Facets | car: `/fuel-types`, `/body-types`; motorcycle: `/vehicle-types`, `/fuel-types`, `/active` | Auth |
| Create / edit / delete | `POST`, `PUT /{id}`, `DELETE /{id}` | SA, AD |

UI rules: make + model + variant is unique. Delete is blocked when vehicles use the model (`MODEL_HAS_VEHICLES`). Build the reusable `<VehicleModelPicker type="CAR|MOTORCYCLE">` here.

#### 1c. Employees

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| List + search + role/status filters | `GET /employees/search`, `/employees/role/{role}` | SA, AD |
| Detail + performance | `GET /employees/{id}`, `/employees/{id}/performance` → `{totalSales, totalRevenue, totalCommission, averageSalePrice}` | detail: Auth · performance: SA, AD |
| Create / edit / delete | `POST /employees`, `PUT /{id}`, `DELETE /{id}` | SA, AD |
| Status | `PUT /employees/{id}/status {status}` | SA, AD |
| Roles (inline on detail) | `GET/POST/DELETE /rbac/employees/{id}/roles/{roleId}` | SA, AD |
| Shared picker | `GET /employees/lookup` | Auth |

UI rules: hide deactivate/suspend on your own record (`SELF_STATUS_CHANGE_FORBIDDEN`). Delete errors: `EMPLOYEE_HAS_SALES`, `EMPLOYEE_HAS_TASKS`, `LAST_SUPER_ADMIN`. Steer users to "Deactivate" rather than "Delete". Build `<EmployeePicker>` on `/employees/lookup`.

---

### Phase 2 — Inventory: cars & motorcycles (≈ 2 weeks)

The core module. Build cars fully, then reuse the components for motorcycles through a generic `VehicleType`.

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Inventory list (table/grid) with filters | `GET /cars/search`, `GET /motorcycles/search` (same filters, freely combined) | Auth |
| Detail: gallery, specs, status, location, documents | `GET /cars/{id}` / `GET /motorcycles/{id}` (includes `allowedActions`) | Auth |
| Movement history tab | `GET /cars/{id}/movements`, `GET /motorcycles/{id}/movements` | Auth |
| Inspections tab | see Phase 3 | Auth |
| Similar vehicles panel | `GET /recommendations/{cars|motorcycles}/{id}/similar?limit=5` | Auth |
| Create / edit (multi-step: model → identity → specs → pricing → media → location) | `POST/PUT /cars[/{id}]`, `POST/PUT /motorcycles[/{id}]` | SA, AD, SM |
| Change status | `PUT /{cars|motorcycles}/{id}/status {status}` | SA, AD, SM |
| Move | `POST /{cars|motorcycles}/{id}/move {locationId}` | SA, AD, SM |
| Delete | `DELETE /{cars|motorcycles}/{id}` | SA, AD |
| Stats strip | `GET /cars/statistics` (SA, AD, SM), `/cars/inventory-value` (SA, AD); motorcycles `/count/{status}`, `/inventory-value`, `/average-price` | as listed |
| Async uniqueness check (motorcycles) | `/motorcycles/exists/vin/{vin}`, `/exists/registration/{reg}` | SA, AD, SM |

UI rules (see [vehicle status diagram](images/vehicle-status-fsm.png)):
- VIN is exactly 17 characters; VIN and registration are unique per vehicle type. Year 1980–2100. Mileage, engine cc and prices ≥ 0.
- Only offer storage locations with free capacity.
- Show the status and move actions that `allowedActions` lists. `RESERVED` and `SOLD` are never manual choices, and `SOLD` vehicles are read-only.
- Purchase price and margin: administrators only (§3.6). A store manager enters the purchase price when adding a vehicle; leave it out of the edit form (omitting it keeps the value).
- `features` is a key/value map; edit it with a repeater.
- Similar vehicles: when `similaritiesAvailable=false`, hide the panel quietly. Show `score` as "% match" and `reason` as a tooltip.

Acceptance: an SM adds a car with images, moves it and sets it to maintenance; the movement appears in history. A SALES user sees inventory read-only.

---

### Phase 3 — Inspections (≈ 1 week)

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Inspection queue | `GET /car-inspections/requiring-inspection`; motorcycles `/failed`, `/requiring-repair` | Auth |
| All inspections (date range, inspector, condition) | `GET /car-inspections`, `/date-range`, `/employee/{id}`; motorcycles `/inspector/{id}`, `/condition/{c}`, `/accident-history` | Auth |
| Create | `POST /car-inspections`, `POST /motorcycle-inspections` | SA, AD, IN, SM |
| Edit | `PUT /…/{id}` | SA, AD, IN |
| Delete | `DELETE /…/{id}` | SA, AD |
| Vehicle detail tab + latest badge | `/car-inspections/car/{carId}`, `/car/{carId}/latest`; motorcycles `/motorcycle/{id}`, `/latest` | Auth |

UI rules: inspection date cannot be in the future. Inspector defaults to the current user for INSPECTOR role. Photos via the file flow (§3.8).

---

### Phase 4 — CRM: clients & inquiries (≈ 1.5 weeks)

#### 4a. Clients

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| List + search + status | `GET /clients/search`, `/clients/status/{status}` | Auth |
| Top buyers widget | `GET /clients/top-buyers` | Auth |
| 360° detail: profile, inquiries, reservations, sales, events | `GET /clients/{id}`, `/inquiries/client/{id}`, `/reservations/client/{id}`, `/sales/client/{id}`, `/events/client/{id}` | Auth (sub-lists follow their module's roles) |
| Create / edit / status | `POST /clients`, `PUT /{id}`, `PUT /{id}/status {status}` | SA, AD, SL |
| Delete | `DELETE /clients/{id}` | SA, AD |
| Statistics | `GET /clients/statistics` → `{totalClients, activeClients, inactiveClients}` | SA, AD |
| Shared picker | `GET /clients/lookup` | Auth |

UI rules: email is unique. Delete is blocked by open inquiries or active reservations; offer "Set inactive" instead.

#### 4b. Inquiries (leads) + AI lead scoring

![Inquiry state machine](images/inquiry-status-fsm.png)

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Lead list with score column and Hot/Warm/Cold chip | `GET /inquiries/search` + `POST /lead-scoring/inquiries/batch {inquiryIds: […≤50]}` | list: SA, AD, SL, SM · score: SA, AD, SL, SM |
| Detail: message, response, vehicle, client, score breakdown | `GET /inquiries/{id}` (with `allowedActions`), `GET /lead-scoring/inquiries/{id}` | SA, AD, SL, SM |
| Create / edit / respond | `POST /inquiries`, `PUT /inquiries/{id}` | SA, AD, SL |
| Assign | `PUT /inquiries/{id}/assign {employeeId}` | SA, AD, SL |
| Status | `PUT /inquiries/{id}/status {status}` | SA, AD, SL |
| Convert → reservation | `POST /inquiries/{id}/convert-to-reservation {depositAmount, expiryDate?, notes?}` → `ReservationResponse` | SA, AD, SL |
| Delete | `DELETE /inquiries/{id}` | SA, AD |
| Statistics | `GET /inquiries/statistics` → `{totalInquiries, statusCounts}` | SA, AD, SL, SM |

UI rules: exactly one vehicle (car **or** motorcycle). Client must be ACTIVE. Filters `assignedEmployeeId` ("Mine") and `followUpBy` (open leads due by that day); `followUpDate` on create and edit. Rows carry a `vehicle` summary (make, model, year, price, photo), as reservations, sales, transactions and events do, so no extra call per row. `RESPONDED` requires response text. Convert needs the vehicle AVAILABLE and deposit > 0 (works for cars and motorcycles); on success, navigate to the new reservation. Batch-score the visible page after it loads; hide the score column when `aiAvailable=false`.

Acceptance: a SALES user creates a lead, sees its score, responds, converts it to a reservation, and the vehicle shows `RESERVED`.

---

### Phase 5 — Pipeline: reservations & sales (≈ 1.5 weeks)

![Sales pipeline](images/sales-pipeline.png)

#### 5a. Reservations

![Reservation state machine](images/reservation-status-fsm.png)

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| List + status tabs | `GET /reservations`, `/status/{status}` | SA, AD, SL, FI, SM |
| Expiring soon / active | `GET /reservations/expiring`, `/active` | SA, AD, SL, FI, SM |
| Detail: expiry countdown, deposit, vehicle, client | `GET /reservations/{id}` (with `allowedActions`) | SA, AD, SL, FI, SM |
| Create / edit | `POST /reservations`, `PUT /{id}` | SA, AD, SL |
| Deposit | `PUT /reservations/{id}/deposit-status {depositPaid}` | SA, AD, SL, FI |
| Cancel | `POST /reservations/{id}/cancel` | SA, AD, SL |
| Convert → sale | `POST /reservations/{id}/convert-to-sale {employeeId?, salePrice?, commissionRate?, paymentMethod?}` → `SaleResponse` | SA, AD, SL |

UI rules: one active (`PENDING`/`CONFIRMED`) reservation per vehicle (`409 RESERVATION_EXISTS`); a vehicle whose earlier reservation was cancelled or expired can be reserved again, so show the reservation history on the vehicle page rather than assuming one reservation; expiry in the future; deposit ≥ 0. Show "Convert to sale" disabled with a checklist (CONFIRMED + deposit paid) when `CONVERT_TO_SALE` is not in `allowedActions`. Expiry runs server-side, so refetch on focus.

#### 5b. Sales

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| List + date range | `GET /sales`, `/sales/date-range` | SA, AD, SL, FI |
| Detail with linked ledger entry | `GET /sales/{id}`, `GET /financial-transactions/sale/{saleId}` | sale: SA, AD, SL, FI · ledger: SA, AD, FI |
| Create (direct) | `POST /sales` | SA, AD, SL |
| Edit | `PUT /sales/{id}` | SA, AD |
| Delete | `DELETE /sales/{id}` | SA |
| KPIs | `GET /sales/revenue/total`, `/commission/total` | SA, AD, FI |
| Salesperson performance | `GET /sales/employee/{id}`, `/sales/employee/{id}/performance?startDate=&endDate=` | SA, AD, SL, FI |

UI rules: price > 0; sale date not in the future; commission previewed live (server is authoritative). The vehicle is read-only after creation (`IMMUTABLE_VEHICLE`). Delete (SA) also removes the sale's own `SALE` ledger row and cancels the reservations the sale fulfilled; it is refused with `409 HAS_FINANCIAL_TRANSACTIONS` only when a non-SALE ledger row (e.g. a refund or fee) was recorded for the vehicle on or after the sale date, so explain that in the confirm dialog. After a sale or a sale delete, invalidate inventory, clients, finance, locations and dashboards (§7.3).

Acceptance: full path inquiry → reservation → deposit paid → sale in the UI, with every side effect visible and every blocked step explaining itself.

---

### Phase 6 — Finance (≈ 1 week)

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Ledger (type, date range, search) | `GET /financial-transactions/search`, `/type/{t}`, `/date-range` | SA, AD, FI |
| Summary cards | `GET /financial-transactions/summary?startDate=&endDate=` → `{totalsByType, salesByPaymentMethod, transactionCount}`; `/total-by-type/{type}` | SA, AD, FI |
| Create (overhead, repair, purchase, fee, refund, deposit) | `POST /financial-transactions` | SA, AD, FI |
| Edit | `PUT /financial-transactions/{id}` | SA, FI |
| Delete | `DELETE /financial-transactions/{id}` | SA |

UI rules: amount > 0, date not in the future, vehicle optional (overhead). `SALE` transactions are read-only and created only by sales, so hide `SALE` from the create form. Payment-method breakdowns come from `salesByPaymentMethod`.

---

### Phase 7 — Operations: tasks & calendar (≈ 1.5 weeks)

#### 7a. Tasks (Kanban)

![Task state machine](images/task-status-fsm.png)

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Board | `GET /tasks/board?assigneeId=&priority=&columnLimit=100&doneLimit=20` → `{columns: {TODO, IN_PROGRESS, REVIEW, DONE}, totals}` | Auth |
| Drag to change status | `PUT /tasks/{id}/status {status}` | Auth |
| List + filters | `GET /tasks/search`, `/tasks/employee/{me}`, `/tasks/overdue` | Auth |
| Create / edit drawer | `POST /tasks`, `PUT /tasks/{id}` | Auth |
| Assign | `PUT /tasks/{id}/assign {employeeId}` | SA, AD, SM |
| Delete | `DELETE /tasks/{id}` | SA, AD, SM |
| Stats widget | `GET /tasks/statistics` → `{totalTasks, overdueTasks, statusCounts, priorityCounts}` | SA, AD, SM |

UI rules: only allow drops that appear in the task's `allowedActions` (fetch the detail on drag start, or apply the diagram's rules). The server refuses other moves with 403. Show "+N more" using `totals`. DONE tasks cannot be deleted. Use optimistic moves with rollback.

#### 7b. Calendar

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Month / week / day | `GET /events/date-range?startDate=&endDate=` | Auth |
| Today / upcoming sidebar | `GET /events/today`, `/events/upcoming` | Auth |
| My events | `GET /events/employee/{me}` (events I attend) | Auth |
| Create / edit modal | `POST /events`, `PUT /events/{id}` — `{type, title, startTime, endTime, carId|motorcycleId?, clientId?, attendeeIds[]?, location?, notes?}` | SA, AD, SM, SL |
| Delete | `DELETE /events/{id}` | SA, AD, SM, SL |

UI rules: end after start; car XOR motorcycle; up to 50 attendees (`<EmployeePicker multiple>`). On update, omitting `attendeeIds` keeps attendees and `[]` clears them. The vehicle is optional, and no event type changes its status. Use type `INSPECTION` with the inspector as attendee to plan inspections: the inspector dashboard counts them.

---

### Phase 8 — Notifications (≈ 1 week)

| Screen | Endpoints | Roles |
|--------|-----------|-------|
| Bell + unread badge | `GET /notifications/me/unread-count` | Auth |
| Dropdown + inbox | `GET /notifications/me`, `PUT /notifications/{id}/read`, `PUT /notifications/me/read-all` | Auth |
| Live push | `GET /notifications/stream/me` (§3.9) | Auth |
| My preferences (per event type × channel: enabled, frequency, severity threshold, quiet hours) | `GET /notifications/preferences/me`, `PUT /notifications/preferences/me` | Auth |
| Admin: templates | `/notifications/templates` (`/latest`, `/channel/{c}`) | SA, AD (delete SA) |
| Admin: event log | `GET /notifications/events` | SA, AD |

UI rules: clicking a notification deep-links via `entityType` + `entityId` using one `entityRoute()` helper. Severity drives colour (`INFO`, `WARN`, `CRITICAL`).

---

### Phase 9 — Dashboards (≈ 1.5 weeks)

Built late on purpose: every widget deep-links into modules that now exist.

| Dashboard | Endpoint | Roles |
|-----------|----------|-------|
| Landing | `GET /dashboard/me` → `{dashboardType, role, data}` — switch on `dashboardType` | Auth |
| Admin | `GET /dashboard/admin` | SA, AD |
| Sales | `GET /dashboard/sales` | SL, AD, SA |
| Inspector | `GET /dashboard/inspector` | IN, AD, SA |
| Finance | `GET /dashboard/finance` | FI, AD, SA |
| Store manager | `GET /dashboard/store-manager` | SM, AD, SA |

UI rules: each widget is an independent card with its own loading and error state. Dashboards are cached server-side for up to 5 min and cleared after any write, so show "updated x min ago" and a refresh button. Dashboards are filtered by the employee's data scope on the server and cached per employee (scope, role and ACL changes clear them); do not filter on the client. AD/SA get a switcher for the other dashboards.

---

### Phase 10 — Administration (≈ 1.5 weeks)

![RBAC authorization](images/rbac-authorization.png)

| Screen | Endpoints | Permission (default roles) |
|--------|-----------|-------|
| Roles + permission matrix (read-only) | `GET /rbac/roles`, `/rbac/roles/{id}`, `/rbac/permissions` (catalog with `group`, `description`), `/rbac/permissions/matrix`, `/rbac/permissions/role/{roleId}` | `rbac:read` (SA, AD) |
| Effective permissions of an employee | `GET /rbac/permissions/employee/{id}` | `rbac:read` (SA, AD) |
| Employee roles (inline on employee detail) | `GET /rbac/employees/{id}/roles` · `POST/DELETE /rbac/employees/{id}/roles/{roleId}` | `rbac:read` · `rbac:roles:assign` (SA, AD) |
| Custom permissions (employee detail tab) | `GET /rbac/employee-permissions/employees/{id}` · `POST` `{permission, reason}` · `DELETE …/permissions/{code}` | `rbac:read` · `rbac:permissions:grant` (SA) |
| Data scopes | `GET/POST /rbac/employees/{id}/scopes`, `PUT/DELETE /rbac/employees/scopes/{scopeId}` | `rbac:read` · `rbac:scopes:manage` (SA, AD) |
| Record sharing (ACL tab on car / client / inquiry / reservation / sale / transaction) | `GET/POST /rbac/acl/{resourceType}/{resourceId}`, `DELETE /rbac/acl/{aclId}` · delete all: `DELETE /rbac/acl/{type}/{id}` | `rbac:read` · `rbac:acl:manage` (SA, AD) · `rbac:acl:purge` (SA) |
| Audit log viewer | `GET /audit-logs?category=&level=&action=&entityId=&performedById=` | `audit-logs:read` (SA, AD) |
| File admin | `/files/statistics`, `/files/{id}/archive`, `/restore`, `/soft`, `/hard`, `/files/cleanup` | `files:admin` / `files:archive` / `files:delete` (SA, AD; archive/restore + SM) |

![RBAC administration guards](images/rbac-admin-guards.png)

UI rules:
- **Roles and permissions are read-only.** There is no create/edit/delete for roles or permissions and no editing of the matrix; render the matrix from `GET /rbac/permissions/matrix` with the catalog's `group` as section headers.
- **Custom grants** use a picker over the catalog (`GET /rbac/permissions`), sending the code (`{"permission": "clients:read", "reason": "…"}`). For a non-SUPER_ADMIN granter, list only permissions in their own `/auth/me` `permissions` and no `rbac:*`. Show grants separately from role permissions on the employee page.
- **Guards** (disable in advance, and map the codes if the server still refuses): nobody edits their own roles, grants, scopes or ACLs (`SELF_MODIFICATION_FORBIDDEN`); SUPER_ADMIN employees — including their account, status and password on the employee screens — and the SUPER_ADMIN/ADMIN roles are editable only by a SUPER_ADMIN (`SUPER_ADMIN_PROTECTED`, `PRIVILEGED_ROLE_FORBIDDEN`); the last SUPER_ADMIN keeps the role and stays active (`LAST_SUPER_ADMIN`); assigning a role twice → `ROLE_ALREADY_ASSIGNED`.
- **Data scope form:** `LOCATION` → storage-location picker (sends the id), `DEPARTMENT` → free text (trimmed), `ASSIGNMENT` → fixed value `OWN`. Only effect and description can be edited afterwards (`SCOPE_TYPE_VALUE_IMMUTABLE`); otherwise delete and re-add.
- **ACL form:** recipient picker for employees (`/employees/lookup`) or roles; the viewer and roles they hold are not selectable.
- Changes take effect on the target's next request (no re-login). All RBAC changes are CRITICAL-audited, so require typed confirmation.

---

### Phase 11 — Hardening & release (≈ 1 week)

Playwright journeys (§8), accessibility pass, route-level code splitting, virtualised long lists, audit of every empty/error/loading state, env configs per environment (backend `CORS_ALLOWED_ORIGINS` must list the frontend origin), and error monitoring tagged with `X-Request-Id`.

---

## 5. Role → Navigation Matrix

| Nav item | SA | AD | SL | IN | FI | SM |
|----------|:--:|:--:|:--:|:--:|:--:|:--:|
| Dashboard | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Inventory › Cars / Motorcycles | ✅ | ✅ | 👁 | 👁 | 👁 | ✅ |
| Inventory › Models | ✅ | ✅ | 👁 | 👁 | 👁 | 👁 |
| Locations | ✅ | ✅ | 👁 | 👁 | 👁 | ✏️ edit only |
| Inspections | ✅ | ✅ | 👁 | ✅ | 👁 | ✏️ create |
| CRM › Clients | ✅ | ✅ | ✅ | 👁 | 👁 | 👁 |
| CRM › Inquiries | ✅ | ✅ | ✅ | — | — | 👁 |
| Sales › Reservations | ✅ | ✅ | ✅ | — | ✏️ deposit | 👁 |
| Sales › Sales | ✅ | ✅ | ✅ | — | 👁 | — |
| Finance | ✅ | ✅ | — | — | ✅ | — |
| Tasks | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Calendar | ✅ | ✅ | ✅ | 👁 | 👁 | ✅ |
| Notifications | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Admin › Employees | ✅ | ✅ | — | — | — | — |
| Admin › Roles & permissions | ✅ | 👁 | — | — | — | — |
| Admin › Audit logs / Files / Templates | ✅ | ✅ | — | — | — | — |

✅ full · ✏️ partial write · 👁 read-only · — hidden. This matrix matches the server's default role → permission matrix (Appendix B, [rbac/README.md](./rbac/README.md) §4). Gate on `permissions` from `/auth/me`, so custom grants are reflected.

---

## 6. Shared Components

| Component | Purpose |
|-----------|---------|
| `DataTable` | `PageResponse` paging, server sort (`sort=`), column visibility, row actions, URL-synced filters, empty/error/loading states |
| `FilterBar` | Typed filters (text, enum multi-select from `/meta/enums`, number range, date range) → query params |
| `EntityForm` + fields | react-hook-form + zod; maps 422 `errors[]` and field-specific 409 codes onto fields |
| `StatusBadge` / `StatusStepper` | Enum → colour/label; transition flow with disabled reasons |
| `ActionBar` | Renders exactly the actions in `allowedActions` |
| `ConfirmDialog` / `TypedConfirmDialog` | Destructive and CRITICAL actions |
| `VehicleModelPicker`, `VehiclePicker` | Cascading make → model → variant; car/motorcycle picker filtered by status |
| `EmployeePicker`, `ClientPicker`, `LocationPicker` | Async search on the lookup endpoints |
| `FileUploader`, `ImageGallery`, `DocumentList` | §3.8 flow, pre-validated with `/meta/file-types` |
| `MoneyDisplay`, `DateTimeDisplay` | §3.7 conventions |
| `KpiCard`, `ChartCard` | Dashboards |
| `AiUnavailable` | Consistent handling of `aiAvailable` / `similaritiesAvailable = false` |
| `EntityLink` / `entityRoute()` | Deep links from notifications, audit logs and dashboard alerts |

---

## 7. Business Rules the UI Must Reflect

The backend enforces all of these; the UI pre-empts them so users rarely see a 409.

### 7.1 Status transitions

| Entity | Diagram |
|--------|---------|
| Cars & motorcycles | ![Vehicle status](images/vehicle-status-fsm.png) |
| Inquiries | see Phase 4b |
| Reservations | see Phase 5a |
| Tasks | see Phase 7a |

### 7.2 Guards to mirror

| Rule / code | UI pre-check |
|-------------|--------------|
| Duplicate VIN, registration, email, location name, model combo | Field error on 409; async check where an `exists` endpoint is available |
| Location full | Picker lists only locations with capacity |
| `MODEL_HAS_VEHICLES`, location has vehicles | Disable delete with a count tooltip |
| Client has open inquiries / active reservations | Disable delete; suggest "Set inactive" |
| `EMPLOYEE_HAS_SALES`, `EMPLOYEE_HAS_TASKS`, `LAST_SUPER_ADMIN`, `SELF_STATUS_CHANGE_FORBIDDEN` | Hide or disable with an explanation |
| Convert inquiry / reservation preconditions | Use `allowedActions`; show a disabled button with a checklist |
| `IMMUTABLE_VEHICLE` (sale), `IMMUTABLE_TRANSACTION` (SALE tx) | Read-only fields |
| `TASK_DONE_CANNOT_DELETE` | Hide delete on DONE |
| Dates: inspection, sale, transaction ≤ today; task due and reservation expiry > now; event end > start | Date-picker min/max |
| `SELF_MODIFICATION_FORBIDDEN`, `SUPER_ADMIN_PROTECTED`, `PRIVILEGED_ROLE_FORBIDDEN`, `RBAC_PERMISSION_GRANT_FORBIDDEN`, `PERMISSION_NOT_HELD`, `LAST_SUPER_ADMIN` | Disable the control in advance: no role/permission/scope/ACL editing on your own row; SUPER_ADMIN rows and the SUPER_ADMIN/ADMIN roles editable only when the viewer holds `ROLE_SUPER_ADMIN`; offer only permissions the viewer holds and no `rbac:*` unless SUPER_ADMIN |

### 7.3 Cross-module query invalidation

| After | Invalidate |
|-------|-----------|
| Vehicle create/update/delete/status/move | vehicles (list, detail, movements), locations, dashboard |
| Inspection write | inspections, vehicle detail, dashboard |
| Inquiry convert | inquiries, reservations, vehicles, dashboard |
| Reservation create/cancel/deposit | reservations, vehicles, client detail, dashboard |
| Sale create/delete or convert-to-sale | sales, reservations, vehicles, clients, finance, locations, dashboard |
| Ledger write | finance, dashboard |
| Task / event write | tasks board + lists / calendar, dashboard |
| Own roles or profile changed | session (`/auth/me`) |
| SSE `notification` | notifications (list, unread count) |

---

## 8. Testing Strategy

| Layer | Tooling | Scope |
|-------|---------|-------|
| Unit | Vitest | zod schemas (mirror backend validation), `can()` helpers, formatters, `entityRoute()` |
| Component | Testing Library + MSW | forms (422/409 mapping), DataTable paging/sort, `allowedActions` rendering |
| Contract | generated types + `tsc` in CI | build fails on incompatible OpenAPI changes |
| E2E | Playwright against `docker-compose-dev.yml` with seed data (`scripts/seed_all.sh`) | role journeys below |

Role journeys:
1. **SM:** add car with images → move it → set maintenance → back to available; movement shows in history.
2. **IN:** work the queue → file an inspection with photos → see it on the vehicle.
3. **SL:** create client → create inquiry → see AI score → respond → convert to reservation → mark deposit → convert to sale.
4. **FI:** see the sale's ledger entry (read-only) → add a repair expense → summary updates.
5. **AD:** create employee → assign role → add LOCATION data scope → see audit entries.
6. **Any:** receive a live notification (task assigned) → click it → land on the task; change own password.

---

## 9. Timeline

Two frontend developers, building on the existing shell.

| Week | Developer A | Developer B |
|------|-------------|-------------|
| 1 | Shared components (DataTable, forms, pickers) | Phase 1 reference data |
| 2–3 | Phase 2 cars → motorcycles | Phase 3 inspections, then motorcycles |
| 4 | Phase 4b inquiries + scoring | Phase 4a clients |
| 5 | Phase 5a reservations | Phase 5b sales |
| 6 | Phase 6 finance | Phase 7a task board |
| 7 | Phase 7b calendar | Phase 8 notifications |
| 8 | Phase 9 dashboards (Admin, Sales, Finance) | Phase 9 dashboards (Inspector, SM, `/me`) |
| 9 | Phase 10 RBAC admin | Phase 10 audit, files, templates |
| 10 | Phase 11 hardening + E2E | Phase 11 hardening + E2E |

**About 10 weeks** for full scope. A first release (Phases 1–5 + bell + Admin dashboard) fits in about 6 weeks.

---

## 10. Definition of Done (per module)

- [ ] All listed screens with loading, empty and error states.
- [ ] Types generated from OpenAPI; no hand-written DTOs and no `any`.
- [ ] zod schemas mirror backend validation (lengths, ranges, required, date rules).
- [ ] 422 and 409 mapped to fields or friendly toasts for every business `code`.
- [ ] Actions driven by `allowedActions` where available; role gating verified for all six seeded users.
- [ ] Cross-module invalidations (§7.3) wired.
- [ ] Unit and component tests; the module's E2E journey passes.
- [ ] Keyboard accessible and responsive down to 1024 px.

---

## Appendix A — Enums

Fetch values and labels at runtime with `GET /meta/enums`. Reference:

| Enum | Values |
|------|--------|
| `RoleType` | SUPER_ADMIN, ADMIN, SALES, INSPECTOR, FINANCE, STORE_MANAGER |
| `CarStatus` | AVAILABLE, RESERVED, SOLD, MAINTENANCE |
| `MotorcycleStatus` | AVAILABLE, RESERVED, SOLD, MAINTENANCE, INSPECTION_PENDING, ON_HOLD, DAMAGED, TRANSFER_PENDING, EXPORTED |
| `MotorcycleVehicleType` | MOTORCYCLE, SCOOTER, SPORT_BIKE, CRUISER, OFF_ROAD, TOURING, NAKED, CAFE_RACER, DIRT_BIKE, MOPED |
| `VehicleType` | CAR, MOTORCYCLE |
| `FuelType` | PETROL, DIESEL, ELECTRIC, HYBRID, CNG, LPG |
| `TransmissionType` | MANUAL, AUTOMATIC, AMT, CVT, DCT |
| `CoolingSystem` | AIR_COOLED, LIQUID_COOLED, OIL_COOLED, AIR_OIL_COOLED |
| `ClientStatus` | ACTIVE, INACTIVE |
| `EmployeeStatus` | ACTIVE, INACTIVE, SUSPENDED |
| `InquiryStatus` | OPEN, IN_PROGRESS, RESPONDED, CLOSED |
| `ReservationStatus` | PENDING, CONFIRMED, FULFILLED, EXPIRED, CANCELLED (FULFILLED = converted to a sale; no actions) |
| `TaskStatus` | TODO, IN_PROGRESS, REVIEW, DONE |
| `TaskPriority` | LOW, MEDIUM, HIGH |
| `TransactionType` | PURCHASE, REPAIR, DEPOSIT, SALE, REFUND, FEE |
| `PaymentMethod` | CASH, LOAN, CHEQUE, ONLINE |
| `FileType` | IMAGE, PDF, EXCEL, CSV, DOCUMENT, OTHER (limits via `/meta/file-types`) |
| `FileStatus` | ACTIVE, DELETED, ARCHIVED |
| `AuditCategory` | CAR, MOTORCYCLE, FINANCIAL_TRANSACTION, SALE, RESERVATION, INQUIRY, CLIENT, EMPLOYEE, INSPECTION, STORAGE_LOCATION, TASK, SYSTEM |
| `AuditLevel` | INFO, REGULAR, HIGH, CRITICAL |
| `NotificationChannel` | IN_APP, EMAIL |
| `NotificationSeverity` | INFO, WARN, CRITICAL |
| `NotificationStatus` | PENDING, SCHEDULED, SENT, FAILED, CANCELLED |
| `NotificationFrequency` | IMMEDIATE, DIGEST |
| `NotificationEventType` | INQUIRY_CREATED, INQUIRY_ASSIGNED, INQUIRY_UPDATED, RESERVATION_CREATED, RESERVATION_EXPIRING, RESERVATION_CANCELLED, SALE_COMPLETED, SALE_PENDING, INSPECTION_DUE, INSPECTION_COMPLETED, INSPECTION_FAILED, TASK_ASSIGNED, TASK_DUE, TASK_OVERDUE, TASK_COMPLETED, PAYMENT_RECEIVED, PAYMENT_OVERDUE, LOCATION_NEAR_CAPACITY, EVENT_REMINDER, DATA_SCOPE_CHANGED, NOTIFICATION_DIGEST |
| `AccessLevel` / `ResourceType` / `SubjectType` (ACL) | READ, WRITE, ADMIN / CAR, CLIENT, INQUIRY, RESERVATION, SALE, TRANSACTION / ROLE, EMPLOYEE |
| `ScopeType` / `ScopeEffect` | LOCATION, DEPARTMENT, ASSIGNMENT / INCLUDE, EXCLUDE |

---

## Appendix B — Endpoint Index

Generated from the controllers. All paths are relative to `/api/v1`. Roles: SA/AD/SL/IN/FI/SM — the roles that hold the endpoint's permission by default (an employee with a custom grant of that permission can call it too); **Auth** = every role (self-service endpoints, or a permission all six roles hold). Self-or-`notifications:admin` ownership checks apply to personal notification and preference endpoints. The permission code each endpoint checks is listed in [rbac/README.md §5](./rbac/README.md#5-endpoint--permission).

<!-- generated from controllers by scripts — do not edit by hand -->

<details>
<summary><b>AuditLog</b> — <code>/audit-logs</code> (1)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/audit-logs` | SA, AD |  |

</details>

<details>
<summary><b>Auth</b> — <code>/auth</code> (6)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/auth/login` | public | `LoginRequest` |
| POST | `/auth/refresh` | public (refresh token in the body) | `RefreshTokenRequest` |
| GET | `/auth/me` | token (401 if anonymous) |  |
| PUT | `/auth/me/password` | token (401 if anonymous) | `ChangePasswordRequest` |
| PUT | `/auth/me/profile` | token (401 if anonymous) | `UpdateMyProfileRequest` |
| GET | `/auth/validate-session` | public |  |
| POST | `/auth/logout` | public | `LogoutRequest` (optional) |

</details>

<details>
<summary><b>Car</b> — <code>/cars</code> (13)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/cars` | SA, AD, SM | `CarRequest` |
| PUT | `/cars/{id}` | SA, AD, SM | `CarRequest` |
| GET | `/cars/{id}` | Auth |  |
| GET | `/cars` | Auth |  |
| DELETE | `/cars/{id}` | SA, AD |  |
| GET | `/cars/search` | Auth |  |
| GET | `/cars/status/{status}` | Auth |  |
| GET | `/cars/location/{locationId}` | Auth |  |
| GET | `/cars/{id}/movements` | Auth |  |
| POST | `/cars/{id}/move` | SA, AD, SM | `MoveVehicleRequest` |
| PUT | `/cars/{id}/status` | SA, AD, SM | `StatusUpdateRequest<CarStatus>` |
| GET | `/cars/statistics` | SA, AD, SM |  |
| GET | `/cars/inventory-value` | SA, AD |  |

</details>

<details>
<summary><b>CarInspection</b> — <code>/car-inspections</code> (10)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/car-inspections` | SA, AD, IN, SM | `CarInspectionRequest` |
| PUT | `/car-inspections/{id}` | SA, AD, IN | `CarInspectionRequest` |
| GET | `/car-inspections/{id}` | Auth |  |
| GET | `/car-inspections` | Auth |  |
| DELETE | `/car-inspections/{id}` | SA, AD |  |
| GET | `/car-inspections/car/{carId}` | Auth |  |
| GET | `/car-inspections/car/{carId}/latest` | Auth |  |
| GET | `/car-inspections/employee/{employeeId}` | Auth |  |
| GET | `/car-inspections/date-range` | Auth |  |
| GET | `/car-inspections/requiring-inspection` | Auth |  |

</details>

<details>
<summary><b>CarModel</b> — <code>/car-models</code> (11)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/car-models` | SA, AD | `CarModelRequest` |
| PUT | `/car-models/{id}` | SA, AD | `CarModelRequest` |
| GET | `/car-models/{id}` | Auth |  |
| GET | `/car-models` | Auth |  |
| DELETE | `/car-models/{id}` | SA, AD |  |
| GET | `/car-models/search` | Auth |  |
| GET | `/car-models/makes` | Auth |  |
| GET | `/car-models/models` | Auth |  |
| GET | `/car-models/variants` | Auth |  |
| GET | `/car-models/fuel-types` | Auth |  |
| GET | `/car-models/body-types` | Auth |  |

</details>

<details>
<summary><b>Client</b> — <code>/clients</code> (11)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/clients` | SA, AD, SL | `ClientRequest` |
| PUT | `/clients/{id}` | SA, AD, SL | `ClientRequest` |
| GET | `/clients/{id}` | Auth |  |
| GET | `/clients` | Auth |  |
| DELETE | `/clients/{id}` | SA, AD |  |
| GET | `/clients/lookup` | Auth |  |
| GET | `/clients/search` | Auth |  |
| GET | `/clients/status/{status}` | Auth |  |
| GET | `/clients/top-buyers` | Auth |  |
| PUT | `/clients/{id}/status` | SA, AD, SL | `StatusUpdateRequest<ClientStatus>` |
| GET | `/clients/statistics` | SA, AD |  |

</details>

<details>
<summary><b>Dashboard</b> — <code>/dashboard</code> (6)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/dashboard/admin` | SA, AD |  |
| GET | `/dashboard/sales` | SL, AD, SA |  |
| GET | `/dashboard/inspector` | IN, AD, SA |  |
| GET | `/dashboard/finance` | FI, AD, SA |  |
| GET | `/dashboard/store-manager` | SM, AD, SA |  |
| GET | `/dashboard/me` | Auth |  |

</details>

<details>
<summary><b>Employee</b> — <code>/employees</code> (11)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/employees` | SA, AD | `EmployeeRequest` |
| PUT | `/employees/{id}` | SA, AD | `EmployeeRequest` |
| GET | `/employees/{id}` | Auth |  |
| GET | `/employees` | SA, AD |  |
| DELETE | `/employees/{id}` | SA, AD |  |
| GET | `/employees/search` | SA, AD |  |
| GET | `/employees/role/{role}` | SA, AD |  |
| GET | `/employees/lookup` | Auth |  |
| GET | `/employees/active` | SA, AD |  |
| PUT | `/employees/{id}/status` | SA, AD | `StatusUpdateRequest<EmployeeStatus>` |
| GET | `/employees/{id}/performance` | SA, AD |  |

</details>

<details>
<summary><b>Event</b> — <code>/events</code> (11)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/events` | SA, AD, SM, SL | `EventRequest` |
| PUT | `/events/{id}` | SA, AD, SM, SL | `EventRequest` |
| GET | `/events/{id}` | Auth |  |
| GET | `/events` | Auth |  |
| DELETE | `/events/{id}` | SA, AD, SM, SL |  |
| GET | `/events/employee/{employeeId}` | Auth |  |
| GET | `/events/client/{clientId}` | Auth |  |
| GET | `/events/date-range` | Auth |  |
| GET | `/events/upcoming` | Auth |  |
| GET | `/events/today` | Auth |  |
| GET | `/events/search` | Auth |  |

</details>

<details>
<summary><b>FileStorage</b> — <code>/files</code> (16)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/files/upload` | Auth |  |
| POST | `/files/upload/batch` | Auth |  |
| GET | `/files/{fileId}` | Auth |  |
| GET | `/files/public/{fileId}` | public — signed `exp` + `sig` |  |
| GET | `/files/{fileId}/metadata` | Auth |  |
| GET | `/files` | Auth |  |
| GET | `/files/type/{fileType}` | Auth |  |
| GET | `/files/source/{uploadSource}` | Auth |  |
| GET | `/files/user/{uploadedBy}` | Auth |  |
| POST | `/files/batch-metadata` | Auth | `List<String>` |
| DELETE | `/files/{fileId}/soft` | SA, AD |  |
| DELETE | `/files/{fileId}/hard` | SA, AD |  |
| PUT | `/files/{fileId}/archive` | SA, AD, SM |  |
| PUT | `/files/{fileId}/restore` | SA, AD, SM |  |
| GET | `/files/statistics` | SA, AD |  |
| POST | `/files/cleanup` | SA, AD |  |

</details>

<details>
<summary><b>FinancialTransaction</b> — <code>/financial-transactions</code> (12)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/financial-transactions` | SA, AD, FI | `FinancialTransactionRequest` |
| PUT | `/financial-transactions/{id}` | SA, FI | `FinancialTransactionRequest` |
| GET | `/financial-transactions/{id}` | SA, AD, FI |  |
| GET | `/financial-transactions` | SA, AD, FI |  |
| DELETE | `/financial-transactions/{id}` | SA |  |
| GET | `/financial-transactions/search` | SA, AD, FI |  |
| GET | `/financial-transactions/sale/{saleId}` | SA, AD, FI |  |
| GET | `/financial-transactions/type/{transactionType}` | SA, AD, FI |  |
| GET | `/financial-transactions/payment-method/{paymentMethod}` | SA, AD, FI |  |
| GET | `/financial-transactions/date-range` | SA, AD, FI |  |
| GET | `/financial-transactions/total-by-type/{transactionType}` | SA, AD, FI |  |
| GET | `/financial-transactions/summary` | SA, AD, FI |  |

</details>

<details>
<summary><b>Inquiry</b> — <code>/inquiries</code> (12)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/inquiries` | SA, AD, SL | `InquiryRequest` |
| PUT | `/inquiries/{id}` | SA, AD, SL | `InquiryRequest` |
| GET | `/inquiries/{id}` | SA, AD, SL, SM |  |
| GET | `/inquiries` | SA, AD, SL, SM |  |
| DELETE | `/inquiries/{id}` | SA, AD |  |
| GET | `/inquiries/search` | SA, AD, SL, SM |  |
| GET | `/inquiries/status/{status}` | SA, AD, SL, SM |  |
| GET | `/inquiries/client/{clientId}` | SA, AD, SL, SM |  |
| PUT | `/inquiries/{id}/status` | SA, AD, SL | `StatusUpdateRequest<InquiryStatus>` |
| POST | `/inquiries/{id}/convert-to-reservation` | SA, AD, SL | `ConvertInquiryToReservationRequest` |
| GET | `/inquiries/statistics` | SA, AD, SL, SM |  |
| PUT | `/inquiries/{id}/assign` | SA, AD, SL | `AssignEmployeeRequest` |

</details>

<details>
<summary><b>LeadScoring</b> — <code>/lead-scoring</code> (2)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/lead-scoring/inquiries/{inquiryId}` | SA, AD, SL, SM |  |
| POST | `/lead-scoring/inquiries/batch` | SA, AD, SL, SM | `LeadScoreBatchRequest` |

</details>

<details>
<summary><b>Meta</b> — <code>/meta</code> (2)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/meta/enums` | Auth |  |
| GET | `/meta/file-types` | Auth |  |

</details>

<details>
<summary><b>Motorcycle</b> — <code>/motorcycles</code> (23)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/motorcycles` | SA, AD, SM | `MotorcycleRequest` |
| PUT | `/motorcycles/{id}` | SA, AD, SM | `MotorcycleRequest` |
| GET | `/motorcycles/{id}` | Auth |  |
| GET | `/motorcycles` | Auth |  |
| DELETE | `/motorcycles/{id}` | SA, AD |  |
| GET | `/motorcycles/search` | Auth |  |
| GET | `/motorcycles/vin/{vinNumber}` | Auth |  |
| GET | `/motorcycles/registration/{registrationNumber}` | Auth |  |
| GET | `/motorcycles/status/{status}` | Auth |  |
| GET | `/motorcycles/location/{locationId}` | Auth |  |
| GET | `/motorcycles/model/{modelId}` | Auth |  |
| GET | `/motorcycles/available` | Auth |  |
| GET | `/motorcycles/needing-attention` | Auth |  |
| GET | `/motorcycles/recent` | Auth |  |
| GET | `/motorcycles/price-range` | Auth |  |
| GET | `/motorcycles/{id}/movements` | Auth |  |
| POST | `/motorcycles/{id}/move` | SA, AD, SM | `MoveVehicleRequest` |
| PUT | `/motorcycles/{id}/status` | SA, AD, SM | `StatusUpdateRequest<MotorcycleStatus>` |
| GET | `/motorcycles/inventory-value` | SA, AD |  |
| GET | `/motorcycles/average-price` | SA, AD, SM |  |
| GET | `/motorcycles/count/{status}` | SA, AD, SM |  |
| GET | `/motorcycles/exists/vin/{vinNumber}` | SA, AD, SM |  |
| GET | `/motorcycles/exists/registration/{registrationNumber}` | SA, AD, SM |  |

</details>

<details>
<summary><b>MotorcycleInspection</b> — <code>/motorcycle-inspections</code> (13)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/motorcycle-inspections` | SA, AD, IN, SM | `MotorcycleInspectionRequest` |
| PUT | `/motorcycle-inspections/{id}` | SA, AD, IN | `MotorcycleInspectionRequest` |
| GET | `/motorcycle-inspections/{id}` | Auth |  |
| GET | `/motorcycle-inspections` | Auth |  |
| DELETE | `/motorcycle-inspections/{id}` | SA, AD |  |
| GET | `/motorcycle-inspections/motorcycle/{motorcycleId}` | Auth |  |
| GET | `/motorcycle-inspections/motorcycle/{motorcycleId}/latest` | Auth |  |
| GET | `/motorcycle-inspections/inspector/{inspectorId}` | Auth |  |
| GET | `/motorcycle-inspections/date-range` | Auth |  |
| GET | `/motorcycle-inspections/failed` | Auth |  |
| GET | `/motorcycle-inspections/requiring-repair` | Auth |  |
| GET | `/motorcycle-inspections/accident-history` | Auth |  |
| GET | `/motorcycle-inspections/condition/{condition}` | Auth |  |

</details>

<details>
<summary><b>MotorcycleModel</b> — <code>/motorcycle-models</code> (13)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/motorcycle-models` | SA, AD | `MotorcycleModelRequest` |
| PUT | `/motorcycle-models/{id}` | SA, AD | `MotorcycleModelRequest` |
| GET | `/motorcycle-models/{id}` | Auth |  |
| GET | `/motorcycle-models` | Auth |  |
| DELETE | `/motorcycle-models/{id}` | SA, AD |  |
| GET | `/motorcycle-models/search` | Auth |  |
| GET | `/motorcycle-models/makes` | Auth |  |
| GET | `/motorcycle-models/models` | Auth |  |
| GET | `/motorcycle-models/variants` | Auth |  |
| GET | `/motorcycle-models/fuel-types` | Auth |  |
| GET | `/motorcycle-models/vehicle-types` | Auth |  |
| GET | `/motorcycle-models/active` | Auth |  |
| GET | `/motorcycle-models/exists/{id}` | Auth |  |

</details>

<details>
<summary><b>Recommendation</b> — <code>/recommendations</code> (2)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/recommendations/cars/{id}/similar` | Auth |  |
| GET | `/recommendations/motorcycles/{id}/similar` | Auth |  |

</details>

<details>
<summary><b>Reservation</b> — <code>/reservations</code> (11)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/reservations` | SA, AD, SL | `ReservationRequest` |
| PUT | `/reservations/{id}` | SA, AD, SL | `ReservationRequest` |
| GET | `/reservations/{id}` | SA, AD, SL, FI, SM |  |
| GET | `/reservations` | SA, AD, SL, FI, SM |  |
| GET | `/reservations/status/{status}` | SA, AD, SL, FI, SM |  |
| GET | `/reservations/client/{clientId}` | SA, AD, SL, FI, SM |  |
| GET | `/reservations/active` | SA, AD, SL, FI, SM |  |
| GET | `/reservations/expiring` | SA, AD, SL, FI, SM |  |
| POST | `/reservations/{id}/convert-to-sale` | SA, AD, SL | `ConvertToSaleRequest` |
| POST | `/reservations/{id}/cancel` | SA, AD, SL |  |
| PUT | `/reservations/{id}/deposit-status` | SA, AD, SL, FI | `DepositStatusRequest` |

</details>

<details>
<summary><b>Sale</b> — <code>/sales</code> (11)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/sales` | SA, AD, SL | `SaleRequest` |
| PUT | `/sales/{id}` | SA, AD | `SaleRequest` |
| GET | `/sales/{id}` | SA, AD, SL, FI |  |
| GET | `/sales` | SA, AD, SL, FI |  |
| DELETE | `/sales/{id}` | SA |  |
| GET | `/sales/client/{clientId}` | SA, AD, SL, FI |  |
| GET | `/sales/employee/{employeeId}` | SA, AD, SL, FI |  |
| GET | `/sales/date-range` | SA, AD, SL, FI |  |
| GET | `/sales/revenue/total` | SA, AD, FI |  |
| GET | `/sales/commission/total` | SA, AD, FI |  |
| GET | `/sales/employee/{employeeId}/performance` | SA, AD, SL, FI |  |

</details>

<details>
<summary><b>StorageLocation</b> — <code>/storage-locations</code> (9)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/storage-locations` | SA, AD | `StorageLocationRequest` |
| PUT | `/storage-locations/{id}` | SA, AD, SM | `StorageLocationRequest` |
| GET | `/storage-locations/{id}` | Auth |  |
| GET | `/storage-locations` | Auth |  |
| GET | `/storage-locations/available` | Auth |  |
| DELETE | `/storage-locations/{id}` | SA, AD |  |
| GET | `/storage-locations/{id}/cars` | Auth |  |
| GET | `/storage-locations/{id}/motorcycles` | Auth |  |
| GET | `/storage-locations/{id}/capacity-check` | Auth |  |

</details>

<details>
<summary><b>Task</b> — <code>/tasks</code> (14)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/tasks` | Auth | `TaskRequest` |
| PUT | `/tasks/{id}` | Auth | `TaskRequest` |
| GET | `/tasks/{id}` | Auth |  |
| GET | `/tasks` | Auth |  |
| DELETE | `/tasks/{id}` | SA, AD, SM |  |
| GET | `/tasks/search` | Auth |  |
| GET | `/tasks/employee/{employeeId}` | Auth |  |
| GET | `/tasks/status/{status}` | Auth |  |
| GET | `/tasks/priority/{priority}` | Auth |  |
| GET | `/tasks/board` | Auth |  |
| GET | `/tasks/overdue` | Auth |  |
| PUT | `/tasks/{id}/status` | Auth | `StatusUpdateRequest<TaskStatus>` |
| PUT | `/tasks/{id}/assign` | SA, AD, SM | `AssignEmployeeRequest` |
| GET | `/tasks/statistics` | SA, AD, SM |  |

</details>

<details>
<summary><b>Notification</b> — <code>/notifications</code> (16)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/notifications/events` | SA, AD | `CreateNotificationEventRequest` |
| POST | `/notifications/jobs` | SA, AD | `CreateNotificationJobRequest` |
| GET | `/notifications/events` | SA, AD |  |
| GET | `/notifications/me` | Auth |  |
| GET | `/notifications/me/unread-count` | Auth |  |
| GET | `/notifications/me/stats` | Auth |  |
| PUT | `/notifications/me/read-all` | Auth |  |
| POST | `/notifications/me/devices` | Auth | `RegisterPushDeviceRequest` |
| GET | `/notifications/me/devices` | Auth |  |
| DELETE | `/notifications/me/devices/{id}` | Auth |  |
| POST | `/notifications/stream-ticket` | Auth |  |
| GET | `/notifications/stream/me` | Auth |  |
| GET | `/notifications/recipient/{recipientType}/{recipientId}` | Auth |  |
| GET | `/notifications/{id}` | Auth |  |
| PUT | `/notifications/{id}/read` | Auth |  |
| PUT | `/notifications/recipient/{recipientType}/{recipientId}/read-all` | Auth |  |
| GET | `/notifications/recipient/{recipientType}/{recipientId}/stats` | Auth |  |
| GET | `/notifications/recipient/{recipientType}/{recipientId}/unread-count` | Auth |  |
| GET | `/notifications/stream/{recipientType}/{recipientId}` | Auth |  |

</details>

<details>
<summary><b>NotificationPreference</b> — <code>/notifications/preferences</code> (7)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/notifications/preferences/me` | Auth |  |
| PUT | `/notifications/preferences/me` | Auth | `MyNotificationPreferenceRequest` |
| POST | `/notifications/preferences` | Auth | `NotificationPreferenceRequest` |
| GET | `/notifications/preferences/{id}` | Auth |  |
| GET | `/notifications/preferences/principal/{principalType}/{principalId}` | Auth |  |
| DELETE | `/notifications/preferences/{id}` | Auth |  |
| GET | `/notifications/preferences` | SA, AD |  |

</details>

<details>
<summary><b>NotificationTemplate</b> — <code>/notifications/templates</code> (7)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/notifications/templates` | SA, AD | `NotificationTemplateRequest` |
| GET | `/notifications/templates/{id}` | SA, AD |  |
| GET | `/notifications/templates/latest` | SA, AD |  |
| GET | `/notifications/templates` | SA, AD |  |
| GET | `/notifications/templates/channel/{channel}` | SA, AD |  |
| PUT | `/notifications/templates/{id}` | SA, AD | `NotificationTemplateRequest` |
| DELETE | `/notifications/templates/{id}` | SA |  |

</details>

<details>
<summary><b>DataScope</b> — <code>/rbac/employees</code> (5)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/rbac/employees/{employeeId}/scopes` | SA, AD |  |
| GET | `/rbac/employees/scopes/{scopeId}` | SA, AD |  |
| POST | `/rbac/employees/{employeeId}/scopes` | SA, AD | `DataScopeRequest` |
| PUT | `/rbac/employees/scopes/{scopeId}` | SA, AD | `DataScopeRequest` |
| DELETE | `/rbac/employees/scopes/{scopeId}` | SA, AD |  |

</details>

<details>
<summary><b>EmployeePermission</b> — <code>/rbac/employee-permissions</code> (6)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| POST | `/rbac/employee-permissions/employees/{employeeId}` | SA | `EmployeePermissionRequest` |
| DELETE | `/rbac/employee-permissions/employees/{employeeId}/permissions/{permission}` (code or id) | SA |  |
| GET | `/rbac/employee-permissions/employees/{employeeId}` | SA, AD |  |
| GET | `/rbac/employee-permissions/employees/{employeeId}/permission-names` | SA, AD |  |
| DELETE | `/rbac/employee-permissions/employees/{employeeId}` | SA |  |
| GET | `/rbac/employee-permissions/{id}` | SA, AD |  |

</details>

<details>
<summary><b>EmployeeRole</b> — <code>/rbac/employees</code> (3)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/rbac/employees/{employeeId}/roles` | SA, AD |  |
| POST | `/rbac/employees/{employeeId}/roles/{roleId}` | SA, AD |  |
| DELETE | `/rbac/employees/{employeeId}/roles/{roleId}` | SA, AD |  |

</details>

<details>
<summary><b>Permission</b> — <code>/rbac/permissions</code> (6, read-only)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/rbac/permissions` | SA, AD |  |
| GET | `/rbac/permissions/matrix` | SA, AD |  |
| GET | `/rbac/permissions/{permissionId}` | SA, AD |  |
| GET | `/rbac/permissions/name/{name}` | SA, AD |  |
| GET | `/rbac/permissions/role/{roleId}` | SA, AD |  |
| GET | `/rbac/permissions/employee/{employeeId}` | SA, AD |  |

</details>

<details>
<summary><b>ResourceACL</b> — <code>/rbac/acl</code> (4)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/rbac/acl/{resourceType}/{resourceId}` | SA, AD |  |
| POST | `/rbac/acl/{resourceType}/{resourceId}` | SA, AD | `ResourceACLRequest` |
| DELETE | `/rbac/acl/{aclId}` | SA, AD |  |
| DELETE | `/rbac/acl/{resourceType}/{resourceId}` | SA |  |

</details>

<details>
<summary><b>Role</b> — <code>/rbac/roles</code> (3, read-only)</summary>

| Method | Path | Roles | Body |
|---|---|---|---|
| GET | `/rbac/roles/{roleId}` | SA, AD |  |
| GET | `/rbac/roles/name/{name}` | SA, AD |  |
| GET | `/rbac/roles` | SA, AD |  |

</details>

---

## Appendix C — Known Backend Limitations

Plan around these until they are fixed on the backend:

| Area | Behaviour | Frontend workaround |
|------|-----------|---------------------|
| Data scopes | LOCATION, ASSIGNMENT and DEPARTMENT scopes apply in every module: lists, totals, statistics and dashboards only contain in-scope records, and by-id calls outside the scope return 403 `DATA_SCOPE_DENIED` ([rbac/README.md §6](rbac/README.md#6-data-scopes-by-module)) | Show totals as returned, never compute "company-wide" numbers on the client, and treat a 403 from a link as "no access" |
| Record ACLs | A grant extends `GET`/`PUT /{id}` for cars, clients, inquiries, reservations, sales and transactions; not applied to lists; delete stays role-only | Show an ACL tab only on those six record types |
| One vehicle's records | No filter for the leads, reservations or transactions of a single vehicle | No such tabs on the vehicle page |
| Dashboards | `avgInspectionTime`, `overduePayments`, `overdueAmount`, `pendingCount`, `pendingAmount`, `pendingTransfers`, `avgMaintenanceTime`, `actionUrl` and `quickActions.items` have no data source | Leave those widgets out |
| Ledger purchase rows | Finance sees the amount of `PURCHASE` transactions, which is a vehicle's purchase price | None; the ledger needs it |

The limitations listed here before (VIN filter, ledger payment-method filters, task transitions, token revocation, inspection queue, event reminders, validation on create, role escalation, car status endpoint) are fixed.

*Keep this plan in sync with `docs/IMPLEMENTATION_STATUS.md`. Regenerate Appendix B when controllers change.*
