# WheelShift Pro — Postman test assets

There is one Postman collection (schema v2.1) per API module and one shared environment. Each collection runs on its own:
it logs in, sets up its own data, runs its scenarios and removes what it created.

```
postman/
├── collections/        01-auth … 24-recommendations (*.postman_collection.json)
├── environments/       wheelshift-local.postman_environment.json
└── fixtures/           wheelshift-sample.png (used by the file-upload requests)
```

## Import

1. In Postman, choose **Import**, then drop in every file from `collections/` and `environments/`.
2. Select the **WheelShift — local** environment (top-right).
3. Start the backend (`server.port=8080`, API prefix `/api/v1`, Flyway seed data V2/V5/V7/V8/V16/V17 applied).
4. Run **01 - Auth** first if you want every token filled at once. You can skip it: every collection logs in by itself.

For the **21 - Files** upload requests in the Postman app, put `postman/fixtures/wheelshift-sample.png` in your Postman
working directory (Settings → General → Working directory), or point the `file` field at it again.

## Run with Newman

Run Newman from the repository root, because the file-upload requests use the relative path `postman/fixtures/…`:

```bash
npm i -g newman
newman run postman/collections/02-storage-locations.postman_collection.json -e postman/environments/wheelshift-local.postman_environment.json

# whole suite, in order, keeping tokens/ids between collections
for c in postman/collections/*.postman_collection.json; do
  newman run "$c" -e postman/environments/wheelshift-local.postman_environment.json \
         --export-environment postman/environments/wheelshift-local.postman_environment.json || break
done
```

`--export-environment` writes the tokens back to the environment file. Leave it out if you don't want the file to change.

## Credentials

| Role | Email | Password | Seeded by |
|---|---|---|---|
| SUPER_ADMIN | superadmin@wheelshift.com | admin123 | V7/V8 (id 100) |
| ADMIN | admin@wheelshift.com | admin123 | V2 + V7 (id 1) |
| SALES | sales.manager@wheelshift.com | admin123 | V2 + V7 (id 2) |
| INSPECTOR | inspector@wheelshift.com | admin123 | V2 + V7 (id 3) |
| FINANCE | finance@wheelshift.com | admin123 | V2 + V7 (id 4) |
| STORE_MANAGER | store@wheelshift.com | admin123 | V2 + V7 (id 5) |
| SCOPED (test user) | scoped.tester@wheelshift.com | Scoped@2026! | created by the collections (STORE_MANAGER) |

The plain password `admin123` comes from the comments in `V2__Seed_Data.sql` and `V7__Assign_Employee_Roles.sql`
("Password for all users: 'admin123'"). The collections never change a seeded user's password. The password-change
scenario in 01 - Auth uses an employee it creates and then deletes.

**Run the API with the `dev` profile.** The demo accounts above are disabled at startup in every other profile
(`DemoAccountsFlywayCallback`), and the `dev` profile also raises the login rate limit per IP so that a full run
(about 40 logins in a few minutes, all from one address) is not answered with `429 TOO_MANY_LOGIN_ATTEMPTS`.
A password change revokes the employee's older tokens: 01 - Auth checks that the old token then gets 401.

The environment variables are `email_<ROLE>` and `password_<ROLE>`. `employeeId_<ROLE>` starts at the seeded id and is
overwritten with the real id from every login response.

## How token handling works

- **Collection auth**: every collection uses `Bearer {{accessToken}}`. Requests that test another role override it
  with `Bearer {{token_<ROLE>}}`, for example `{{token_SALES}}`. Authentication tests use *No auth*, a garbage token
  or `{{expiredToken}}`.
- **Shared helper**: the helper `wsAuth` is stored as JavaScript source in the collection variable `wsAuthLib`. Scripts
  load it with `eval(pm.collectionVariables.get('wsAuthLib'))`.
- **Collection pre-request script** (runs before every request):
  - Calls `wsAuth.ensureMain()`. If `accessToken` is empty, or `tokenExpiresAt` is less than 30 s away, it sends
    `POST /api/v1/auth/login` with `pm.sendRequest`, using the credentials of `mainRole` (default `SUPER_ADMIN`). It
    then stores `accessToken` and `tokenExpiresAt` (epoch ms).
  - Sets per-request values: `uniq`, `randVin`/`randMotoVin` (17 characters, no I/O/Q), `randReg`, UTC ISO timestamps
    (`isoNow`, `isoMinus2h`, `isoPlus7d`, …) and dates (`today`, `lastMonth`, …).
- **Role pre-request**: a request that uses `{{token_<ROLE>}}` calls `wsAuth.ensureRole('<ROLE>')`. This logs that role
  in only if `token_<ROLE>` is missing or about to expire, then stores `token_<ROLE>` and `tokenExpiresAt_<ROLE>`.
- **No refresh endpoint**: the API is stateless JWT. `AuthResponse` has `accessToken`, `tokenType` and
  `tokenExpiresAt`, but no refresh token. `refreshToken` stays empty and "refresh" means logging in again.
- **Collection test script** (runs after every request):
  - Checks that responses are JSON. Requests tagged `[binary]` are skipped.
  - Logs `HTTP status / code / detail / field errors` for every 4xx/5xx.
  - If a request whose name does not contain `401` gets a 401, it clears all cached tokens so the next request logs in
    again. This covers a server restarted with a new secret.
- **`expiredToken`**: an HS384 JWT that expired in January 2024, signed with the **default dev `jwt.secret`**. If your
  server runs with a different `JWT_SECRET`, the "expired token — 401 TOKEN_EXPIRED" requests get `INVALID_TOKEN`
  instead.

## Response contract asserted

- Success: `{ success: true, message, data, timestamp }`. Lists are `data.content / pageNumber / pageSize /
  totalElements / totalPages / first / last` (page size is capped at 100).
- Errors: `{ type, title, status, detail, instance, code, timestamp, errors[] }`. Every error request checks the HTTP
  status and `code`. Validation requests also check the field names in `errors[].field`.

| Situation | Status | code |
|---|---|---|
| Bean validation (`@Valid` body) | **422** | VALIDATION_ERROR (+ `errors[]`) |
| Malformed JSON / bad enum / bad date in body | 400 | MALFORMED_REQUEST |
| Bad path/query type, unknown enum in URL | 400 | INVALID_PARAMETER_TYPE |
| Missing required query param | 400 | MISSING_PARAMETER |
| Action endpoint without body and without legacy query param | 400 | INVALID_ARGUMENT |
| Unknown sort field | 400 | INVALID_SORT_FIELD |
| Not found | 404 | RESOURCE_NOT_FOUND |
| Business rule (`BusinessException`) | **409** | rule-specific, e.g. RESERVATION_EXISTS, HAS_FINANCIAL_TRANSACTIONS |
| Duplicate (VIN, email, name…) | 409 | DUPLICATE_RESOURCE |
| No token / bad token / expired token | 401 | AUTHENTICATION_REQUIRED / INVALID_TOKEN / TOKEN_EXPIRED |
| `/auth/me*` without a valid token (auth paths are permitAll) | 401 | SESSION_EXPIRED |
| Wrong role (`@PreAuthorize`) or not-self | 403 | ACCESS_DENIED |
| Record outside data scope | 403 | DATA_SCOPE_DENIED |

## Run order and coverage

Folders in each collection follow the same pattern: Setup → Happy path (chained create → read → list/search → update →
status transitions) → Validation → Conflicts → Not found → Auth & authorization → (Data scope) → Cleanup.
Created ids are saved to environment variables (`carId`, `clientId`, `reservationId`, …). Unknown ids use `999999`.

| # | Collection | Requests | Covers |
|---|---|---|---|
| 01 | Auth | 38 | Login (super admin + one per role → `token_<ROLE>`), /me, validate-session, profile, logout, password change (INVALID_CURRENT_PASSWORD, PASSWORD_UNCHANGED), ACCOUNT_INACTIVE, AUTHENTICATION_FAILED, SESSION_EXPIRED, 401 codes |
| 02 | Storage Locations | 39 | CRUD, available, capacity check, cars/motorcycles at location, LOCATION_FULL, CAPACITY_BELOW_CURRENT_COUNT, LOCATION_HAS_VEHICLES, duplicate name |
| 03 | Car Models | 31 | CRUD, search, makes/models/variants/fuel/body types, duplicate make+model+variant, MODEL_HAS_VEHICLES |
| 04 | Motorcycle Models | 31 | CRUD, search, lookups, vehicle types, active, exists, duplicate, MODEL_HAS_VEHICLES |
| 05 | Cars | 84 | CRUD, search/filter/paging/sort, move + movements, status transitions (INVALID_STATUS_TRANSITION), statistics, inventory value, duplicate VIN/registration, CAR_HAS_TRANSACTIONS, **data scope**: out-of-scope car → 403 DATA_SCOPE_DENIED, hidden from lists, cannot create there; scope removed afterwards |
| 06 | Car Inspections | 31 | CRUD, by car/latest/employee/date-range/requiring-inspection, FUTURE_INSPECTION_DATE |
| 07 | Motorcycles | 57 | Every lookup endpoint (VIN, registration, status, location, model, available, recent, price range, …), move, status transitions, statistics, exists, MOTORCYCLE_HAS_TRANSACTIONS |
| 08 | Motorcycle Inspections | 30 | CRUD, by motorcycle/latest/inspector/date-range/failed/repair/accident/condition, FUTURE_INSPECTION_DATE |
| 09 | Clients | 41 | CRUD, lookup/search/status/top buyers/statistics, status changes, duplicate email, CLIENT_HAS_OPEN_INQUIRIES |
| 10 | Inquiries | 58 | CRUD, search, assign, workflow OPEN→IN_PROGRESS→RESPONDED→CLOSED (RESPONSE_REQUIRED, INVALID_STATUS_TRANSITION), convert to reservation (INVALID_INQUIRY_STATUS, VEHICLE_NOT_AVAILABLE, NO_VEHICLE_ASSOCIATED), MULTIPLE_VEHICLES, CLIENT_NOT_ACTIVE |
| 11 | Reservations | 87 | Car and motorcycle reservations (carId XOR motorcycleId: SINGLE_VEHICLE_REQUIRED / VEHICLE_REQUIRED), **reserve → cancel → reserve again**, RESERVATION_EXISTS, CAR/MOTORCYCLE_NOT_AVAILABLE, deposit, DEPOSIT_NOT_PAID, convert to sale, INVALID_EXPIRY_DATE, CLIENT_HAS_ACTIVE_RESERVATIONS, INVALID_CAR_STATUS, **data scope** |
| 12 | Sales | 85 | Car and motorcycle sales, queries, revenue/commission/performance, CAR/MOTORCYCLE_ALREADY_SOLD, IMMUTABLE_VEHICLE, INVALID_SALE_DATE; **delete rules**: (a) delete → vehicle AVAILABLE and own SALE ledger row removed; (a2) earlier REPAIR doesn't block; (b) REFUND after the sale → 409 HAS_FINANCIAL_TRANSACTIONS; **data scope** |
| 13 | Financial Transactions | 50 | CRUD, search/type/payment/date-range/totals/summary, INVALID_TRANSACTION_DATE, IMMUTABLE_TRANSACTION (auto SALE row), update = SUPER_ADMIN/FINANCE only |
| 14 | Employees | 39 | CRUD, list/search/role/lookup/active/performance, status, duplicate email, SELF_STATUS_CHANGE_FORBIDDEN, SUPER_ADMIN_PROTECTED (ADMIN editing/suspending the super admin), EMPLOYEE_HAS_TASKS |
| 15 | Tasks | 35 | CRUD, search/board/overdue/statistics, assign, status workflow, INVALID_DUE_DATE, TASK_DONE_CANNOT_DELETE |
| 16 | Events | 30 | CRUD, by employee/client/date range, upcoming/today/search, INVALID_END_TIME, MULTIPLE_VEHICLES |
| 17 | Dashboard | 21 | Each role's dashboard and /me; wrong role → 403 |
| 18 | Notifications | 57 | Events/jobs (admin), inbox /me (unread, stats, read, read-all, stream ticket), recipient views (self-or-admin, NOT_NOTIFICATION_RECIPIENT), preferences, templates |
| 19 | RBAC | 113 | Roles and the permission catalog / matrix (read-only; removed create/edit endpoints → 405), employee roles (ROLE_ALREADY_ASSIGNED / ROLE_NOT_ASSIGNED), **Escalation guards** (ADMIN assigning SUPER_ADMIN/ADMIN → PRIVILEGED_ROLE_FORBIDDEN, self-assignment and own scopes → SELF_MODIFICATION_FORBIDDEN, touching the super admin → SUPER_ADMIN_PROTECTED), custom permission grants by code (UNKNOWN_PERMISSION), **Custom grant changes access** (INSPECTOR + `inquiries:read` → GET /inquiries 200 → revoke → 403), **Data scope setup** (LOCATION INCLUDE for the scoped test employee; INVALID_SCOPE_VALUE, SCOPE_TYPE_VALUE_IMMUTABLE), **Resource ACL grants** (INSPECTOR gets READ/WRITE on one inquiry, then revoked; unknown record/recipient, self-grant), scope teardown |
| 20 | Audit Logs | 14 | All filters, bad enums, role access |
| 21 | Files | 27 | Upload / batch upload (multipart), metadata, download, listings, batch metadata, archive/restore, soft/hard delete, statistics, cleanup, INVALID_FILE_SIGNATURE |
| 22 | Meta | 6 | Enums, file types |
| 23 | Lead Scoring | 15 | Single and batch scoring (works with or without the AI service: `aiAvailable`), batch size validation |
| 24 | Recommendations | 14 | Similar cars/motorcycles (fallback `similaritiesAvailable=false`), 404 |

**Total: 1033 requests.**

## Data used and side effects

- Seeded storage locations: `seedLocationId=1` (MG Road Hub) is the in-scope location and `otherLocationId=2` (Hebbal
  Branch) is out of scope. The car/motorcycle model is the first one returned by `/car-models` and `/motorcycle-models`.
- Data-scope folders create **scoped.tester@wheelshift.com** once (STORE_MANAGER). The Reservations and Sales scope
  folders give it SALES temporarily and remove it again. Each folder deletes the scope it added.
- Records the API won't delete are left behind on purpose: the DONE task (TASK_DONE_CANNOT_DELETE), notification
  events/jobs, and audit rows. Some cleanup deletes for vehicles and clients with reservation history accept 200 or 409.
- SSE streams (`/notifications/stream/**`) are not in the collections because they never complete. Only the stream
  ticket is tested.

## Known quirks the tests point at

- `POST /cars` and `POST /motorcycles` validate only the `OnCreate` group. `@Size`/`@Min`/`@Max` (for example the
  17-character VIN) are not checked on create. "Create car — 16-char VIN — 422" therefore fails today (201), and the
  car it creates is deleted in Cleanup.
- `LAST_SUPER_ADMIN` is not exercised. If a second super admin existed, that request would delete the real super admin.
