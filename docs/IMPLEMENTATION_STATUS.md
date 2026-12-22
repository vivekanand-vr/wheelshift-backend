# WheelShift Pro — Implementation & Test Status

**Last Updated:** December 10, 2026 (issues 031–039: catalogue/RBAC caching, dashboards on database aggregates, MySQL integration tests (Testcontainers, CI), V20/V23/V27 rollbacks, reservation expiry releases the vehicle, notification retries with FAILED/CANCELLED, production Kafka settings; earlier security fixes: token revocation (V28), demo accounts disabled outside dev, login rate limiting, SVG/active-content uploads refused, remaining data-scope read paths; earlier: permission-based RBAC: permission catalog and role matrix in code, every endpoint gated by a permission, custom grants enforced, escalation guards; earlier: data scopes in every module, repeat reservations (V27), sale delete with its own ledger row, motorcycle flows, data-scope/ACL enforcement, cache eviction; API contract hardening merged in PR #15)  
**Spec Reference:** [`BUSINESS_LOGIC.md`](./BUSINESS_LOGIC.md)

Track progress for every business logic operation defined in the spec.  
The **WheelShift Developer** agent reads this file to know which areas need attention.

---

## Legend

| Symbol | Meaning |
|--------|---------|
| ✅ | Complete — all MUST rules implemented / all required test cases written |
| ⚠️ | Partial — some rules implemented or some test cases written |
| ❌ | Not started |
| N/A | Not applicable (auto-generated, read-only, or out of scope) |

---

## Vehicle Management — Cars

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 1.1 | Add a new car | `POST /api/v1/cars` | ✅ | VIN/reg uniqueness, capacity, model guard, location count, `@PreAuthorize` | ✅ | `CarServiceImplTest` — happy path, duplicate VIN, duplicate reg, model not found, location full, location not found |
| 1.2 | Update a car | `PUT /api/v1/cars/{id}` | ✅ | VIN/reg uniqueness on update, move routed through `applyCarMove`, `@PreAuthorize` | ✅ | Duplicate VIN on update, reg on update, not found |
| 1.3 | Delete a car | `DELETE /api/v1/cars/{id}` | ✅ | RESERVED/SOLD guard, financial-tx guard, location count decrement, `@PreAuthorize` | ✅ | All guards covered, happy path |
| 1.4 | Update car status | `PUT /api/v1/cars/{id}/status` | ✅ | Manual changes only between `AVAILABLE` and `MAINTENANCE` (`VehicleStatusRules`, the same set `allowedActions` advertises); `→ RESERVED/SOLD` and `RESERVED/SOLD →` give 409 `INVALID_STATUS_TRANSITION` (use the reservation / sale endpoints); the `status` field of `POST`/`PUT /cars` follows the same rules, `@PreAuthorize` | ✅ | `CarServiceImplTest` — full transition matrix, general update, create |
| 1.5 | Move car to location | `POST /api/v1/cars/{id}/move` | ✅ | Capacity check, old/new count, `CarMovement` record, `movedBy` from security context, `@PreAuthorize` | ✅ | Happy path, location full, `movedBy` with/without auth |

---

## Vehicle Management — Motorcycles

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 2.1 | Add a new motorcycle | `POST /api/v1/motorcycles` | ✅ | VIN/reg uniqueness, capacity, model guard, location count, model+location set after mapper, `@PreAuthorize` | ✅ | Same coverage as BL 1.1 |
| 2.2 | Update a motorcycle | `PUT /api/v1/motorcycles/{id}` | ✅ | VIN/reg uniqueness on update, move routed through `applyMotorcycleMove`, `@PreAuthorize` | ✅ | |
| 2.3 | Delete a motorcycle | `DELETE /api/v1/motorcycles/{id}` | ✅ | RESERVED/SOLD guard, financial-tx guard, location count decrement, `@PreAuthorize` | ✅ | |
| 2.4 | Update motorcycle status | `PUT /api/v1/motorcycles/{id}/status` | ✅ | Any manual change except `→ RESERVED/SOLD` and `RESERVED/SOLD →` (409 `INVALID_STATUS_TRANSITION`); `EXPORTED` frees the location slot; the `status` field of `POST`/`PUT /motorcycles` follows the same rules, `@PreAuthorize` | ✅ | `MotorcycleServiceImplTest` — full transition matrix, general update (EXPORTED), create |
| 2.5 | Move motorcycle to location | `POST /api/v1/motorcycles/{id}/move` | ✅ | Capacity check, old/new count, `MotorcycleMovement` record, `movedBy`, `@PreAuthorize` | ✅ | |

---

## Vehicle Model Catalog

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 3.1 | Create car model | `POST /api/v1/car-models` | ✅ | make+model+variant uniqueness, `@Transactional(rollbackFor)`, audit `REGULAR`, `@PreAuthorize(SA,AD)` | ✅ | `CarModelServiceImplTest` — happy path, duplicate make+model+variant, audit level REGULAR |
| 3.1 | Update car model | `PUT /api/v1/car-models/{id}` | ✅ | uniqueness-on-update (`existsByMakeAndModelAndVariantAndIdNot`), not-found guard, audit `REGULAR`, `@PreAuthorize(SA,AD)` | ✅ | duplicate on update, not found |
| 3.1 | Create motorcycle model | `POST /api/v1/motorcycle-models` | ✅ | Same as car model | ✅ | `MotorcycleModelServiceImplTest` — same coverage |
| 3.1 | Update motorcycle model | `PUT /api/v1/motorcycle-models/{id}` | ✅ | Same as car model | ✅ | |
| 3.2 | Delete car model | `DELETE /api/v1/car-models/{id}` | ✅ | `MODEL_HAS_VEHICLES` guard (`getCars().isEmpty()`), audit `HIGH`, `@PreAuthorize(SA,AD)` | ✅ | model has cars, not found, audit level HIGH, `resolveCurrentEmployee` with/without auth |
| 3.2 | Delete motorcycle model | `DELETE /api/v1/motorcycle-models/{id}` | ✅ | `MODEL_HAS_VEHICLES` guard (`getMotorcycles().isEmpty()`), audit `HIGH`, `@PreAuthorize(SA,AD)` | ✅ | Same coverage |

---

## Vehicle Inspections

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 4.1 | Create inspection | `POST /api/v1/*-inspections` | ✅ | Future-date guard, vehicle/inspector existence, relationship wiring via `getReferenceById`, audit `REGULAR`, `@PreAuthorize(SA,AD,IN,SM)` | ✅ | happy path, car/motorcycle not found, inspector not found, future date, audit level, auth/no-auth audit field |
| 4.2 | Update inspection | `PUT /api/v1/*-inspections/{id}` | ✅ | Future-date block on non-null date, inspector re-wired on update, audit `REGULAR`, `@PreAuthorize(SA,AD,IN)` | ✅ | happy path, not found, future date, null date (no throw), inspector not found on update, inspector wired |
| 4.3 | Delete inspection | `DELETE /api/v1/*-inspections/{id}` | ✅ | Existence check, audit `HIGH`, `@PreAuthorize(SA,AD)` | ✅ | happy path, not found, audit HIGH |

---

## Vehicle Movements

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 5.1 | Auto-created movement record | (internal — triggered by BL 1.5 / 2.5) | ✅ | `fromLocation` nullable, `movedAt` set to now, `movedBy` from security context | ✅ | Covered under BL 1.5 / 2.5 tests |

---

## Storage Location Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 6.1 | Create storage location | `POST /api/v1/storage-locations` | ✅ | Name uniqueness, audit `REGULAR`, `@PreAuthorize(SA,AD)` | ✅ | happy path, duplicate name, audit level, auth/no-auth audit field |
| 6.2 | Update storage location | `PUT /api/v1/storage-locations/{id}` | ✅ | Name uniqueness-on-update (`existsByNameAndIdNot`), capacity-below-current-count block, audit `REGULAR`, `@PreAuthorize(SA,AD,SM)` | ✅ | happy path, not found, duplicate name on update, capacity below current |
| 6.3 | Delete storage location | `DELETE /api/v1/storage-locations/{id}` | ✅ | Has-vehicles guard, audit `HIGH`, `@PreAuthorize(SA,AD)` | ✅ | happy path, not found, location has vehicles, audit HIGH |
| 6.4 | Capacity threshold alerts (80% / 100%) | (automated side effect) | ✅ | `StorageLocationCapacityScheduler` — hourly scan; alerts `LOCATION_NEAR_CAPACITY` to ACTIVE SM, AD, SA employees when a location **crosses** 80 % or 100 % (the level is stored in `last_capacity_alert_level`, V35); same level again only after `storage.capacity.realert-after-hours` (24 h); dropping below 80 % resets; `isFull=true` payload key at 100%; deduplicates recipients across roles; ShedLock (55 m / 5 m) | ✅ | `StorageLocationCapacitySchedulerTest` — thresholds, payload, recipients, second run → no alert, NEAR→FULL, cool-down, reset |

---

## Client Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 7.1 | Create client | `POST /api/v1/clients` | ✅ | Email uniqueness, audit `REGULAR`, `@PreAuthorize(SA,AD,SALES)` | ✅ | `ClientServiceImplTest` — happy path, duplicate email, audit REGULAR, auth/no-auth audit field |
| 7.2 | Update client | `PUT /api/v1/clients/{id}` | ✅ | Email uniqueness on update (`existsByEmailAndIdNot`), audit `REGULAR`, `@PreAuthorize(SA,AD,SALES)` | ✅ | happy path, not found, duplicate email on update, null email skips check |
| 7.3 | Delete client | `DELETE /api/v1/clients/{id}` | ✅ | Open-inquiry guard (`OPEN`/`IN_PROGRESS`), active-reservation guard (`PENDING`/`CONFIRMED`), audit `HIGH`, `@PreAuthorize(SA,AD)` | ✅ | happy path, not found, open inquiry throws, active reservation throws, audit HIGH |
| 7.4 | Increment purchase count (internal) | (triggered by BL 11.1) | ✅ | Increments `totalPurchases`; `lastPurchase` = the sale date (never moves backwards), recomputed from the remaining sales on sale edit/delete | ✅ | happy path increments count and sets lastPurchase, not found |

---

## Employee Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 8.1 | Create employee | `POST /api/v1/employees` | ✅ | Email uniqueness, BCrypt password hash, audit `CRITICAL`, `@PreAuthorize(SA,AD)` | ✅ | `EmployeeServiceImplTest` — happy path, duplicate email, null password (no hash), audit CRITICAL, auth audit field |
| 8.2 | Assign role | `POST /api/v1/rbac/employees/{id}/roles/{roleId}` | ✅ | `rbac:roles:assign`; `RbacAdministrationGuard`: no self-assignment, SUPER_ADMIN/ADMIN roles and SUPER_ADMIN targets only by SUPER_ADMIN, 409 `ROLE_ALREADY_ASSIGNED`; audit `CRITICAL` | ✅ | `RoleServiceImplTest.Assign` — happy path, privileged role, self, SUPER_ADMIN target, already assigned, not found |
| 8.3 | Update employee status | `PUT /api/v1/employees/{id}/status` | ✅ | Self-INACTIVE/SUSPENDED guard (`SELF_STATUS_CHANGE_FORBIDDEN`), SUPER_ADMIN accounts only by SUPER_ADMIN (`SUPER_ADMIN_PROTECTED`, also on update/delete), last active SUPER_ADMIN (`LAST_SUPER_ADMIN`), audit `CRITICAL`, `@PreAuthorize(SA,AD)` | ✅ | happy path, not found, self→INACTIVE throws, self→SUSPENDED throws, self→ACTIVE allowed, other employee→INACTIVE allowed, audit CRITICAL |
| 8.5 | Edit employee / reset password | `PUT /api/v1/employees/{id}`, `PUT /api/v1/employees/{id}/password` | ✅ | The edit needs no password and never changes it or the status (409 `PASSWORD_NOT_EDITABLE` / `STATUS_NOT_EDITABLE`; password required on create only, `OnCreate` group); the reset endpoint (`employees:write`) hashes the new password, revokes the employee's tokens, audit `CRITICAL` `PASSWORD_RESET`; not for yourself (`SELF_PASSWORD_RESET_FORBIDDEN`, use `PUT /auth/me/password`), SUPER_ADMIN accounts only by SUPER_ADMIN | ✅ | `EmployeeServiceImplTest` — edit with password / status refused, reset happy path, self reset refused, SUPER_ADMIN protected; `EmployeeRequestValidationTest` |
| 8.6 | Forgot password / invitation | `POST /api/v1/auth/forgot-password`, `POST /api/v1/auth/reset-password` | ✅ | Single-use links (`password_reset_tokens`, V40, SHA-256 hashed): reset 30 min, invitation 72 h; forgot always answers 200 (no account probing), rate-limited with the login limiter; reset sets the password, revokes tokens, deletes the employee's other links, audit `CRITICAL`; creating an employee without a password emails an invitation | ✅ | `PasswordResetServiceImplTest` (hashed, unknown email, expired/used/invalid, invitation), `EmployeeServiceImplTest` |
| 8.7 | Refresh tokens (mobile app) | `POST /api/v1/auth/refresh`, `rememberMe` on login and password change | ✅ | `refresh_tokens` (V46, SHA-256 hashed), 30 days (`REFRESH_TOKEN_TTL_DAYS`), single use with rotation, reuse ends that device's session, tied to `employees.token_version` | ✅ | `MobileSessionJpaTest`, `AuthServiceImplTest` |
| 8.4 | Delete employee | `DELETE /api/v1/employees/{id}` | ✅ | Sales guard (`EMPLOYEE_HAS_SALES`), tasks guard (`EMPLOYEE_HAS_TASKS`), last-SUPER_ADMIN guard (`LAST_SUPER_ADMIN`), audit `CRITICAL`, `@PreAuthorize(SA,AD)` | ✅ | happy path, not found, has sales throws, has tasks throws, last SA throws, not-last SA deletes, audit CRITICAL |

---

## Inquiry Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 9.1 | Create inquiry | `POST /api/v1/inquiries` | ✅ | Client ACTIVE check, single-vehicle discriminator (car XOR motorcycle), default OPEN, relationship wiring, audit `REGULAR`, `@Transactional(rollbackFor)` | ✅ | `InquiryServiceImplTest` — happy path, client not found, client not ACTIVE, car not found, both vehicles provided throws, relationship wired |
| 9.2 | Assign inquiry | `PUT /api/v1/inquiries/{id}/assign` | ✅ | Employee existence check, previous assignee tracking, audit `HIGH`, `@PreAuthorize(SA,AD,SALES)`, implemented in `InquiryServiceImpl.assignInquiry`; employee validation added to `updateInquiry` | ✅ | `InquiryServiceImplTest.AssignInquiry` — happy path, inquiry not found, employee not found, previous assignee captured in audit, audit level HIGH; `UpdateInquiry` — employee validation tests |
| 9.3 | Update inquiry status | `PUT /api/v1/inquiries/{id}/status` | ✅ | Status transition validation (OPEN→IN_PROGRESS→RESPONDED→CLOSED, OPEN→CLOSED), RESPONDED requires response text check, audit `HIGH` | ✅ | valid transitions, invalid transitions throw, RESPONDED without response text throws, audit HIGH |
| 9.4 | Convert inquiry to reservation | `POST /api/v1/inquiries/{id}/convert-to-reservation` `{depositAmount, expiryDate?, notes?}` | ✅ | Vehicle AVAILABLE check, status validation (OPEN/IN_PROGRESS), deposit > 0 check, creates reservation via `ReservationService`, updates inquiry status to IN_PROGRESS, audit `HIGH`, handles both cars and motorcycles, `@PreAuthorize(SA,AD,SL)` (car or motorcycle) | ✅ | `InquiryServiceImplTest.ConvertToReservation` — 10 tests: happy path (car & motorcycle), inquiry not found, invalid status (CLOSED), zero/negative deposit, vehicle not AVAILABLE, no vehicle associated, audit level HIGH |
| 9.5 | Delete inquiry | `DELETE /api/v1/inquiries/{id}` | ✅ | CLOSED inquiry with associated sale guard (`saleRepository.existsByCarId`), audit `HIGH` | ✅ | happy path, not found, closed inquiry with sale throws |

---

## Reservation Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 10.1 | Create reservation | `POST /api/v1/reservations` | ✅ | Vehicle AVAILABLE check, one active (`PENDING`/`CONFIRMED`) reservation per vehicle (`existsByCarIdAndStatusIn`, 409 `RESERVATION_EXISTS`; a vehicle can be reserved again after cancel/expiry — V27 dropped `uk_reservation_car`), data-scope guard on the vehicle and client, expiry future validation, depositAmount ≥ 0, vehicle status → RESERVED, relationship wiring, audit `REGULAR`, `@Transactional(rollbackFor)` | ✅ | `ReservationServiceImplTest` — happy path, validations (expiry date, deposit amount), car not available, duplicate reservation, relationships wired, audit logged |
| 10.2 | Cancel reservation | `POST /api/v1/reservations/{id}/cancel` | ✅ | CONFIRMED/PENDING status required (FULFILLED → 409 `RESERVATION_FULFILLED`), vehicle status revert to AVAILABLE only while it is RESERVED, audit `HIGH` | ✅ | happy path (confirmed & pending), expired/cancelled throw, not found, audit HIGH |
| 10.3 | Expire reservations (scheduler) | (automated) | ✅ | Status → EXPIRED, vehicle status revert (only if RESERVED), audit `HIGH` with null performedBy | ✅ | batch expiry, car status guard (only saves if RESERVED) |
| 10.4 | Update deposit status | `PUT /api/v1/reservations/{id}/deposit-status` `{depositPaid}` | ✅ | Updates `depositPaid` boolean, audit `REGULAR` | ✅ | happy path, not found |
| 10.5 | Convert reservation to sale | `POST /api/v1/reservations/{id}/convert-to-sale` | ✅ | CONFIRMED status + depositPaid validation, employeeId existence check; optional agreed `salePrice`, `commissionRate`, `paymentMethod`; full sale creation via `SaleService.createSale()` with all BL 11.1 side effects (vehicle→SOLD, storage count decrement, client purchase increment, financial transaction), handles both Car and Motorcycle via `VehicleType` discriminator, reservation status updated to FULFILLED, audit `CRITICAL`, `@PreAuthorize(SA,AD,SL)` (car or motorcycle) | ✅ | 7 tests: happy path for car, happy path for motorcycle, no vehicle associated, invalid status (non-CONFIRMED), deposit not paid, employee not found, reservation not found |
| 10.6 | Edit reservation | `PUT /api/v1/reservations/{id}` | ✅ | Cannot change `status` or `depositPaid` (409 `STATUS_NOT_EDITABLE`; echoing the current value is allowed — use `/cancel`, `/convert-to-sale`, `/deposit-status`); a changed expiry date must be in the future and after the reservation date (`INVALID_EXPIRY_DATE`), and only an active reservation's dates can move; audit `REGULAR` | ✅ | `ReservationServiceImplTest` — status/deposit refused, re-activation refused, past expiry, expiry before reservation date, terminal reservation |

---

## Sales Processing

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 11.1 | Create sale | `POST /api/v1/sales` | ✅ | Vehicle-not-SOLD guard, selling employee must be ACTIVE (`EMPLOYEE_NOT_ACTIVE`, also on convert-to-sale), salePrice > 0, saleDate not-in-future, commission calc (`calculateCommission()`), vehicle → SOLD, client purchase count increment, reservation status → CONFIRMED, storage location count decrement, auto-create `FinancialTransaction` (type SALE, linked by `sale_id`), client `lastPurchase` = sale date, relationship wiring, audit `CRITICAL`, `@Transactional(rollbackFor)` | ✅ | `SaleServiceImplTest` — happy path with all side effects, price validations (zero/negative/null/future date), car not found, car already sold, client/employee not found, commission calculation, financial transaction creation, reservation update, no storage location handling |
| 11.2 | Update sale | `PUT /api/v1/sales/{id}` | ✅ | Vehicle-ID immutability guard (`IMMUTABLE_VEHICLE`), salePrice > 0, saleDate not-in-future (`INVALID_SALE_DATE`), commission re-calculated on every update (price or rate), the linked `SALE` ledger row (`financial_transactions.sale_id`, V33) follows price and date, client `lastPurchase` follows the latest sale date, audit `HIGH` | ✅ | happy path, rate-only change, ledger sync, future date, changing car throws, not found |
| 11.3 | Delete sale | `DELETE /api/v1/sales/{id}` (`SA` only) | ✅ | Deletes the sale's own `SALE` ledger row(s) with it; blocked (409 `HAS_FINANCIAL_TRANSACTIONS`) only by a non-SALE ledger row for the vehicle dated on/after `saleDate` (`existsPostSaleActivityForCar/ForMotorcycle`), vehicle status revert to AVAILABLE, client.totalPurchases decrement (if > 0), audit `CRITICAL` | ✅ | happy path with reverts (own SALE row removed), post-sale ledger activity throws, earlier history does not block, not found, zero purchases edge case |

---

## Financial Transactions

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 12.1 | Create financial transaction | `POST /api/v1/financial-transactions` | ✅ | Amount > 0 validation, transactionDate not-in-future validation, car existence check (optional — can be null for overhead), car relationship wiring, audit `CRITICAL`, `@Transactional(rollbackFor)`; auto-creation triggered by BL 11.1 (Sale) | ✅ | `FinancialTransactionServiceImplTest` — happy path, amount validations (zero/negative/null), date in future throws, car not found, relationship wired, overhead transaction without car |
| 12.2 | Update financial transaction | `PUT /api/v1/financial-transactions/{id}` | ✅ | SALE-type immutability guard (`IMMUTABLE_TRANSACTION` — requires SA authorization), audit `CRITICAL` | ✅ | happy path, SALE type update throws, not found |
| 12.3 | Delete financial transaction | `DELETE /api/v1/financial-transactions/{id}` (`SA` only) | ✅ | Existence check, audit `CRITICAL` | ✅ | happy path, not found, audit before deletion |

---

## Task Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 13.1 | Create task | `POST /api/v1/tasks` | ✅ | Assignee ACTIVE check, default status=TODO/priority=MEDIUM, future dueDate validation, relationship wiring, audit `REGULAR`, `@Transactional(rollbackFor)` | ✅ | `TaskServiceImplTest` — happy path, without assignee, due date in past throws, assignee not found, assignee not ACTIVE throws, audit REGULAR |
| 13.2 | Update task status | `PUT /api/v1/tasks/{id}/status` `{status}` | ✅ | BL 13.2 enforced (`TaskTransitions`, shared with `allowedActions`): task managers (`tasks:assign`) any status, the assignee `TODO → IN_PROGRESS → REVIEW` only, others 403 `TASK_TRANSITION_NOT_ALLOWED`; `PUT /tasks/{id}` routes a `status` through the same check and keeps the assignee when `assigneeId` is omitted (`DELETE /tasks/{id}/assignee` unassigns); REVIEW notifies assignee and creator, DONE notifies the creator (`tasks.created_by_id`, V32); audit `REGULAR` | ✅ | `TaskServiceImplTest` — role × transition matrix, edit with status, partial edit keeps assignee, notifications |
| 13.3 | Overdue task detection (scheduler) | (automated) | ✅ | `OverdueTaskScheduler` — daily at 08:00 (configurable via `task.overdue.cron`); finds tasks via `TaskRepository.findOverdueTasks(now)`; notifies assignee (if set) and all AD/SA/SM employees with `TASK_OVERDUE`; skips duplicate notification when manager equals assignee; deduplicates recipients across roles; ShedLock (1 h / 5 m); each notification in its own read-write transaction (`notifyEmployeeInNewTransaction`), as in the event-reminder and capacity schedulers | ✅ | `OverdueTaskSchedulerTest` — noOverdueTasks_noNotifications, assigneeNotified, noAssignee_onlyManagersNotified, managerIsAssignee_notifiedOnce, payloadContainsRequiredFields, multipleOverdueTasks_allNotified, deduplicatedRecipient_notifiedOncePerTask |
| 13.4 | Delete task | `DELETE /api/v1/tasks/{id}` | ✅ | Existence check, audit `HIGH`; DONE status guard blocks deletion (`TASK_DONE_CANNOT_DELETE` — preserves audit trail; future enhancement: check for linked Inspection/Sale records when Task entity relationships are added), `@PreAuthorize(SA,AD,SM)` | ✅ | 3 tests: happy path (TODO task), not found, DONE task deletion blocked with error code verification |

---

## Event Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 14.1 | Create event | `POST /api/v1/events` | ✅ | Optional `clientId`, `attendeeIds[]` (≤ 50), `location`, `notes` (V26); `/events/client/{id}` and `/events/employee/{id}` return real data; endTime > startTime validation, optional vehicle (car XOR motorcycle), no event changes the vehicle status (V44), relationship wiring, audit `REGULAR`, `@Transactional(rollbackFor)` | ✅ | `EventServiceImplTest` — happy path, endTime before startTime throws, both vehicles throws, car not found, motorcycle not found, TEST_DRIVE leaves the car status alone, relationship wired, audit REGULAR; `OptionalVehicleJpaTest` — saved with a car, a motorcycle and no vehicle (real database) |
| 14.2 | Event reminders (scheduler) | (automated) | ✅ | `EventReminderScheduler` — hourly (configurable via `event.reminder.check-interval-ms`); one 1 h reminder (events starting in [now, now+90m)) and one 24 h reminder ([now+90m, now+25h)) per event, marked in `events.reminder_*_sent_at` (V35, cleared on reschedule); recipients = the event's ACTIVE attendees (fetched with the event); an event without attendees falls back to the ACTIVE SM, AD, SA employees; title falls back to `name` | ✅ | `EventReminderSchedulerTest` — windows, once per event, attendees only, inactive attendee skipped, no-attendee fallback |

---

## File Management

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 15.1 | Upload file | `POST /api/v1/files/upload` | ✅ | Type/size validation, UUID generation, ACTIVE status set, REGULAR audit log; bytes stored through `FileStorageBackend` (`local` disk or `s3` bucket, `file.storage.type`); `UPLOAD` row in `file_access_logs` | ✅ | happyPath, emptyFile, fileTooLarge, statusActive, auditLogged, access log written |
| 15.2 | Delete file | `DELETE /api/v1/files/{id}` | ✅ | Soft-delete sets DELETED status (HIGH audit); hard-delete removes physical file + DB record (HIGH audit, audited before delete); `@PreAuthorize` `files:delete` on controller | ✅ | softDelete happyPath/notFound/auditLevel; hardDelete happyPath/auditOrder/notFound |
| 15.3 | Access file | `GET /api/v1/files/{id}`, `GET /files/public/{id}` (signed) | ✅ | Served from the storage backend; every view/download writes `file_access_logs` (VIEW inline / DOWNLOAD attachment, `employee:<id>` or `signed-url`, client IP and user agent) after commit, in its own transaction, never failing the download; soft delete logs DELETE (hard delete removes the file's rows by FK cascade and is in the audit log); `GET /files/{id}/access-log` (`files:admin`) | ✅ | `FileAccessLoggerTest` (actor/IP, signed, after commit, failure swallowed), `FileStorageServiceImplTest` |
| 15.4 | Storage backends | `file.storage.type=local\|s3` | ✅ | `LocalFileStorageBackend` (base path; container needs the `/app/uploads` volume) and `S3FileStorageBackend` (AWS SDK v2; S3-compatible via `file.storage.s3.endpoint`); downloads keep streaming through `/api/v1/files/...`; startup fails on an unknown type, missing bucket/region, half-set keys or an unreachable bucket; `scripts/migrate-uploads-to-s3.sh` copies local uploads | ✅ | `LocalFileStorageBackendTest`, `S3FileStorageBackendTest` (mocked client), `FileStorageTypeCheckTest`; no MinIO/LocalStack integration test yet |

---

## RBAC Administration

| BL Ref | Operation | Endpoint | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|----------|:-----------:|------------|:-----------:|------------|
| 16.1 | Roles and permissions (read-only) | `GET /api/v1/rbac/roles…`, `GET /api/v1/rbac/permissions…`, `GET /api/v1/rbac/permissions/matrix` | ✅ | Six fixed roles (`RoleType`), 75-permission catalog (`PermissionCode`) and role matrix (`RolePermissions`) defined in code; create/update/delete of roles and permissions and role↔permission editing removed; `RbacCatalogSyncServiceImpl` mirrors catalog and matrix into the tables at start-up | ✅ | `RolePermissionsTest`, `PermissionServiceImplTest`, `RoleServiceImplTest.Reading`, `RbacCatalogSyncServiceImplTest` (from empty, idempotent, legacy V5 rows) |
| 16.2 | Assign/remove role to employee | `POST/DELETE /api/v1/rbac/employees/{id}/roles/{roleId}` | ✅ | `rbac:roles:assign`; guards: `SELF_MODIFICATION_FORBIDDEN`, `SUPER_ADMIN_PROTECTED`, `PRIVILEGED_ROLE_FORBIDDEN`, `LAST_SUPER_ADMIN`, `ROLE_ALREADY_ASSIGNED`/`ROLE_NOT_ASSIGNED`; audit `CRITICAL` | ✅ | `RoleServiceImplTest`, `RbacAdministrationGuardTest` |
| 16.3 | Custom permission grants | `POST/DELETE /api/v1/rbac/employee-permissions/employees/{id}…` | ✅ | `rbac:permissions:grant`; catalog codes only (422 `UNKNOWN_PERMISSION`); not to yourself; non-SUPER_ADMIN only permissions they hold and never `rbac:*`; grants become authorities on the next request; audit `CRITICAL` | ✅ | `EmployeePermissionServiceImplTest`, `EndpointAccessMatrixTest.customGrantChangesAccess` |
| 16.4 | Data scopes | `POST /api/v1/rbac/employees/{employeeId}/scopes`, `PUT/DELETE /rbac/employees/scopes/{id}` | ✅ | `rbac:scopes:manage`; guards as above; LOCATION must be an existing storage-location id, ASSIGNMENT `OWN`, DEPARTMENT trimmed non-blank (422 `INVALID_SCOPE_VALUE`); type/value immutable on update (422 `SCOPE_TYPE_VALUE_IMMUTABLE`); duplicate guard; audit `CRITICAL`; `DATA_SCOPE_CHANGED` notification | ✅ | `DataScopeServiceImplTest` |
| 16.5 | Resource ACL grants | `POST /api/v1/rbac/acl/{type}/{id}`, `DELETE /rbac/acl/{aclId}` | ✅ | `rbac:acl:manage` (`rbac:acl:purge` for delete-all); record must exist (404), recipient must exist (422 `ACL_SUBJECT_NOT_FOUND`), no grant to yourself or a role you hold, SUPER_ADMIN grants only by SUPER_ADMIN; `grantedBy` = authenticated employee; duplicate guard; audit `CRITICAL` | ✅ | `ResourceACLServiceImplTest` |

---

## Notification System

| BL Ref | Operation | Impl Status | Impl Notes | Test Status | Test Notes |
|--------|-----------|:-----------:|------------|:-----------:|------------|
| 17.1 | Notification generation (triggered by events) | ✅ | `createNotificationEvent` persists event, auto-generates `IN_APP` job from payload `recipientId`/`recipientType`, publishes to Kafka via `kafkaProducer.publishJob`; dedup key prevents duplicate jobs; audit `REGULAR`; `@Transactional(rollbackFor)`; `@PreAuthorize(SA,AD)` on create-event endpoint | ✅ | `NotificationServiceImplTest` — happyPath (event+job+Kafka), noRecipientInPayload (no job), dedupKeyExists (no 2nd job), auditLevelRegular, auth/no-auth audit field |
| 17.2 | Delivery rules (quiet hours, opt-out, digest) | ✅ | **Opt-out** (job creation): checks `NotificationPreference.enabled=false` and skips job creation; **Severity threshold** (job creation): filters events below `preference.severityThreshold`; **Publishing**: only `PENDING` jobs, after the creating transaction commits; **Quiet hours** (consumer): in the preference's `timeZone` (V36) or `notification.default-time-zone`, exact event type or the `ALL` preference; reschedules to the end of the quiet period with `status=SCHEDULED`; **Digest batching** (scheduler): `NotificationDigestScheduler` is the only sender of `SCHEDULED` jobs; the consumer skips non-`PENDING` / not-yet-due jobs; **Failures** (V42): a failed Kafka send or delivery marks the job `FAILED` (`retries`+1, `lastError`); `NotificationRepublishScheduler` re-sends it after back-off (`notification.delivery.backoff-seconds`·2^(n−1), max 1 h) and marks it `CANCELLED` after `notification.delivery.max-attempts`; `PENDING` jobs never delivered (lost send, full executor) are re-sent after `stuck-after-seconds`; gauge `wheelshift.notifications.pending.stuck`; a digest is only marked `SENT` when its send is acknowledged; an unreadable message or missing job still goes to `notification.jobs.inapp.DLT`. `FAILED`/`CANCELLED` jobs stay in the inbox and unread count; stats count them | ✅ | `NotificationServiceImplTest` (digest job not published, after-commit publish, stats), `NotificationKafkaConsumerTest` (non-PENDING skipped, digest message, quiet hours in zone, ALL fallback, delivery failure → FAILED), `NotificationKafkaProducerTest`, `NotificationRepublishSchedulerTest`, `NotificationDigestSchedulerTest` |
| 17.3 | Mark notification as read | `PUT /api/v1/notifications/{id}/read` | ✅ | Fetches job, enforces recipient-only ownership (`validateNotificationOwnership` — `NOT_NOTIFICATION_RECIPIENT`); `notifications:admin` (SA/AD) bypass; sets `sentAt`+`status=SENT` when unread; audit `REGULAR`; `@PreAuthorize(isAuthenticated())` on controller (was broken `EMPLOYEE` role — fixed) | ✅ | happyPath, alreadyRead_noSave, notFound, ownershipViolation throws, adminCanMarkAny, auditLevelRegular, unauthenticatedSkipsOwnershipCheck |
| 17.4 | Email delivery | `notification.jobs.email` | ✅ | EMAIL jobs are created when the recipient enabled an EMAIL preference (off by default); `EmailNotificationConsumer` mails them via `JavaMailSender` (SMTP from `spring.mail.*`; log-only without `SPRING_MAIL_HOST`), marks `SENT`; a mail failure marks the job `FAILED` (`retries`/`lastError`) for the republisher (17.2); no address → `CANCELLED`; admin-created jobs (`POST /notifications/jobs`) are now published | ✅ | `EmailNotificationConsumerTest`, `NotificationServiceImplTest` (EMAIL opt-in, admin job published) |
| 17.5 | Workflow notifications | (side effects) | ✅ | After commit, failure-isolated (`NotificationEventHelper.notifyAfterCommit`, never notifies the actor): `INQUIRY_ASSIGNED` → assignee; `TASK_ASSIGNED` / `TASK_IN_REVIEW` / `TASK_COMPLETED`; `RESERVATION_CREATED` / `CANCELLED` / `EXPIRED` / `EXPIRING` (24 h before, once) → ACTIVE store managers; `SALE_COMPLETED` → ACTIVE finance + seller; `INSPECTION_FAILED` → ACTIVE store managers | ✅ | service tests per workflow, `NotificationEventHelperTest` |
| 17.6 | Push notifications (mobile app) | `/api/v1/notifications/me/devices`, `notification.jobs.push` | ✅ | The app registers its Firebase token (`push_devices`, V47); an employee with a reachable phone gets a `PUSH` job beside `IN_APP` (a preference can turn it off); `PushNotificationConsumer` applies quiet hours and sends through Firebase Cloud Messaging (`FCM_CREDENTIALS_FILE`; log-only without it); dead tokens are deleted; opening a push marks the inbox item read | ✅ | `PushNotificationConsumerTest`, `FcmPushSenderTest`, `MobileSessionJpaTest`, `NotificationServiceImplTest`. Not yet tried against the real Firebase service |

---

## API Contract & Platform (December 2026)

Merged in PR #15 (`fix/api-contract-g01-g21`); later rows (motorcycle flows, data scopes in every module, repeat reservations, sale delete) were added on follow-up branches. Full suite: 666 passing tests. Full contract: [`FRONTEND_IMPLEMENTATION_PLAN.md`](./FRONTEND_IMPLEMENTATION_PLAN.md) §3.

| Area | Status | Notes | Tests |
|------|:------:|-------|:-----:|
| Method security on every controller | ✅ | Every controller method is gated by a catalog permission (`hasAuthority`), or is a listed self-service/public endpoint; role access identical to the former `hasAnyRole` lists | ✅ `EndpointAccessMatrixTest` (baseline `src/test/resources/rbac/endpoint-roles-baseline.csv`) |
| Login hardening | ✅ | Generic 401 `AUTHENTICATION_FAILED`; 403 `ACCOUNT_INACTIVE` only with a correct password; `AuthService` | ✅ `AuthServiceImplTest` |
| Login rate limiting | ✅ | Redis counters shared by all instances: 20 attempts/min per client IP, 5 failures/15 min per email (configurable `auth.login.rate-limit.*`); 429 `TOO_MANY_LOGIN_ATTEMPTS` + `Retry-After`; success resets the email count; `LOGIN_LOCKOUT` audit `HIGH`; fails open when Redis is down; prod uses `server.forward-headers-strategy=native` for the real client IP | ✅ `LoginAttemptServiceImplTest`, `AuthServiceImplTest` |
| Token revocation | ✅ | `employees.token_version` (V28) in a `ver` claim; the filter refuses non-ACTIVE accounts (401 `ACCOUNT_DISABLED`) and stale versions (401 `TOKEN_REVOKED`); version incremented on own/admin password change, deactivation and `POST /auth/logout-all`; `PUT /auth/me/password` returns a fresh token | ✅ `JwtAuthenticationFilterTest`, `AuthServiceImplTest`, `EmployeeServiceImplTest` |
| Production start-up safety | ✅ | Demo accounts (V2/V7/V8, `admin123`) disabled at startup outside `dev` (`DemoAccountsFlywayCallback`); first SUPER_ADMIN from `BOOTSTRAP_ADMIN_EMAIL`/`_PASSWORD` (`BootstrapAdminInitializer`); `spring.flyway.clean-disabled=true` except the test profile (also in the Maven plugin); startup fails with the default JWT secret outside dev/test or a secret under 32 bytes (`JwtSecretGuard`) | ✅ `ProductionSafetyTest` |
| Session context | ✅ | Effective permissions (role + custom), position, status, dataScopes, tokenExpiresAt | ✅ |
| Self-service account | ✅ | `PUT /auth/me/password` (revokes older tokens, returns a new one), `PUT /auth/me/profile`, `POST /auth/logout-all` | ✅ |
| Response envelope | ✅ | `ApiResponse<T>` everywhere (auth, notifications, RBAC); deletes return 200 | ✅ |
| Pagination & sorting | ✅ | Global `sort=field,dir` (`SortParameterFilter`, `PageRequests`), size ≤ 100, `PageResponse` everywhere, 400 `INVALID_SORT_FIELD` | ✅ `PageRequestsTest` |
| SSE security | ✅ | `/notifications/me*`, `/stream/me`, single-use stream ticket, heartbeat, self-or-admin on by-recipient endpoints | ✅ `SseTicketServiceImplTest` |
| Signed file URLs | ✅ | HMAC, time-bucketed expiry; `GET /files/public/{id}` | ✅ `FileUrlSignerTest` |
| Typed DTOs | ✅ | Statistics, finance summary, employee performance (now scoped to the employee), converts, `/dashboard/me` | ✅ `EmployeePerformanceTest` |
| Notification preferences access | ✅ | `isAuthenticated()` + ownership; `/preferences/me` | — |
| Picker lookups | ✅ | `/employees/lookup`, `/clients/lookup` | — |
| JSON action bodies | ✅ | 12 action endpoints; query params deprecated | ✅ `CarControllerActionsTest` |
| `allowedActions` | ✅ | Cars, motorcycles, inquiries, reservations, tasks | ✅ `AllowedActionsServiceImplTest` |
| Movement history | ✅ | `/cars/{id}/movements`, `/motorcycles/{id}/movements`; data-scoped by the vehicle's current location | ✅ `VehicleMovementServiceImplTest` |
| File upload/serve safety | ✅ | SVG, HTML, XML and JS refused for every file type; served `Content-Type` from a server allow-list (unknown → `application/octet-stream`); only images, PDF and plain text inline; restrictive `Content-Security-Policy`; RFC 6266 file names | ✅ `FileServingHeadersTest`, `FileStorageServiceImplTest` |
| ID arrays | ✅ | `galleryImageIds`, `documentFileIds` are arrays | — |
| CORS config | ✅ | `CORS_ALLOWED_ORIGINS`, exposes `X-Request-Id` | ✅ `CorsConfigTest` |
| UTC dates | ✅ | `…Z` everywhere; JVM + Hibernate UTC; 400 `MALFORMED_REQUEST` | ✅ `UtcDateTimeJsonTest` |
| OpenAPI export | ✅ | `scripts/export-openapi.sh`, `mvn -Popenapi -DskipTests verify` (profile not yet run in CI) | — |
| Event client / attendees | ✅ | V26 migration + rollback | ✅ `EventClientAttendeesTest` |
| Task board | ✅ | `GET /tasks/board` | ✅ `TaskBoardTest` |
| Metadata | ✅ | `/meta/enums`, `/meta/file-types` | ✅ `MetaServiceImplTest` |
| Motorcycle reservations & sales | ✅ | Reservation and sale services accept `carId` XOR `motorcycleId`; cancel/expiry/delete release the right vehicle; motorcycle ledger entry; dashboards handle motorcycle sales | ✅ `MotorcycleReservationAndSaleTest` |
| Data scope enforcement | ✅ | Every module: `DataScopeFilter.restriction()` → `ScopeContext` (resolved once per request), `ScopeSpecifications` in queries, `check(...)` on by-id reads/writes and creates. LOCATION, ASSIGNMENT and DEPARTMENT combined with AND; covers cars, motorcycles (incl. movement history and inventory value), locations, inspections (every list), inquiries, AI lead scoring and similar-vehicle recommendations, tasks, sales, reservations, clients, ledger, events, employee directory, statistics/totals and all dashboards (module table: [`rbac/README.md`](./rbac/README.md) §6); EXCLUDE honoured; fail-closed; 403 `DATA_SCOPE_DENIED` (ACL READ overrides for the six ACL resource types) | ✅ `DataScopeFilterImplTest`, `DataScopeEnforcementTest`, `DataScopeEverywhereTest`, `DataScopeReadPathsTest`, `ScopeSpecificationsJpaTest` (H2) |
| Record ACL enforcement | ✅ | `@recordAccess` on `GET`/`PUT /{id}`; level comparison fixed (READ < WRITE < ADMIN) | ✅ `AuthorizationFixesTest` |
| Authorization helper clean-up | ✅ | `AuthorizationHelperService`, `SessionService` and the DB-permission helpers of `AuthorizationService` removed; `allowedActions` computed from permissions; notification ownership uses `notifications:admin` | ✅ `AuthorizationFixesTest`, `TokenAndAuthorityTest`, `AllowedActionsServiceImplTest`, `CurrentEmployeeTest` |
| Dashboard cache eviction | ✅ | `DashboardCacheEvictionAspect` clears the 5 dashboard caches after commit of any business write (incl. `add*`/`remove*`) and any write in `service.impl.rbac` (scope, role, permission, ACL changes); dashboards are cached per employee; `/dashboard/me` uses the cache | ✅ `DashboardCacheEvictionAspectTest` |
| Car search by VIN | ✅ | `GET /cars/search?vin=` filters (case-insensitive, partial), alone or with the other filters; one `Specification` for scoped and unscoped callers | ✅ `CarServiceImplTest` (scoped/unscoped/blank) |
| Ledger by sale / payment method | ✅ | `financial_transactions.sale_id` (V33) and `payment_method` (V37, copied from the sale and back-filled); `/financial-transactions/sale/{id}`, `/payment-method/{m}` and the search filters resolve and are scoped | ✅ `FinancialTransactionServiceImplTest` (criteria checked against the entity) |
| List paging | ✅ | `/events/date-range`, `/events/today`, `/events/upcoming` page and count in the database; `/employees/search` honours `role` (RBAC) and `status`; `/employees/role/{role}` filters on the RBAC role; motorcycle inspection lists page in the database (never 400 past the end) | ✅ `ListEndpointsPagingTest` |
| Inspections by employee / requiring inspection | ✅ | `car_inspections.inspector_id` (V38, set from the recording employee, back-filled by unique name): `/car-inspections/employee/{id}`; `/car-inspections/requiring-inspection` = unsold cars with no inspection in N days (scoped, paged) | ✅ `ListEndpointsPagingTest` |
| Dashboards include motorcycles | ✅ | Motorcycle counts and per-type breakdowns next to the car figures (`*Motorcycles`, `*Vehicles`, `motorcyclesByStatus`, `byType`); value, age, aging list, featured, maintenance, failed inspections cover both types; inspector personal stats from both inspection types; `needingInspection` real; all scoped | ✅ `DashboardJpaTest` (H2), `DashboardIT` (MySQL) |
| Repeat reservations | ✅ | V27 drops `uk_reservation_car`; `Reservation.car`/`motorcycle` are `@ManyToOne`, `Car.reservations` is a list. One active (`PENDING`/`CONFIRMED`) reservation per vehicle; reserve → cancel/expire → reserve again works; a car sale fulfils all active reservations (→ `CONFIRMED`), as for motorcycles | ✅ `ReservationServiceImplTest`, `MotorcycleReservationAndSaleTest` |
| Sale delete | ✅ | Removes the sale's own `SALE` ledger row(s); blocked only by non-SALE ledger activity dated on/after the sale | ✅ `SaleServiceImplTest` |
| Dashboard queries | ✅ | `DashboardQueries`: counts, sums, averages and per-month groups in the database (scoped by `Specification`), lists as bounded pages; the number of statements does not grow with the data. Expiring-reservation quick action is now scoped | ✅ `DashboardJpaTest` (figures unscoped/scoped, statement count fixed as sales grow), `DashboardPlaceholdersTest`, `DashboardIT` |
| Catalogue and RBAC caching | ✅ | Redis regions `carModels`, `motorcycleModels` (1 h), `roles`, `permissions` (2 h) next to the dashboards; explicit keys, evicted on every write; methods return `ArrayList` (JSON-typed serializer). Metadata and the permission matrix are in-memory constants, not cached; unused regions removed | ✅ `CatalogueCachingTest`, `RedisCacheSerializationTest` |
| Reservation expiry releases the vehicle | ✅ | Expiry job sets the car/motorcycle back to `AVAILABLE` (unless sold); V41 releases vehicles left `RESERVED` by earlier expiries (logged in `v41_released_vehicles`) | ✅ `ReservationExpiryReleaseTest`, `SchedulerWritesIT` (MySQL) |
| Integration tests (MySQL) | ✅ | `*IT` classes on Testcontainers MySQL 8 + Redis (`IntegrationTestBase`; Kafka without broker, scheduled jobs off via `wheelshift.scheduling.enabled=false`), run by Failsafe in `mvn verify` and in CI (`.github/workflows/ci.yml`); skipped without Docker. Cover: all Flyway migrations + Hibernate validate, parallel sales and atomic location slots (018), ledger by sale/payment method (021), event paging (023), expiry job writes (009/036), dashboards. JaCoCo: `target/site/jacoco`, `jacoco-it`, `jacoco-merged` | ✅ `MigrationsIT`, `SalesAndLedgerIT`, `SchedulerWritesIT`, `PagingIT`, `DashboardIT` |
| Kafka for production | ✅ | Topics declared with `wheelshift.kafka.topic.partitions/replicas/min-insync-replicas`; prod profile: RF 3, `min.insync.replicas` 2, SASL_SSL (SCRAM) — `KafkaProductionGuard` refuses to start with less; compose pins `apache/kafka:4.1.2` with auto-create off ([`deployment/KAFKA.md`](./deployment/KAFKA.md)) | ✅ `KafkaProductionGuardTest` |
| Migration rollbacks | ✅ | A rollback script for every migration from V27 on, plus V20 and V23 | ✅ `MigrationRollbackCoverageTest` |
| 401 codes | ✅ | `TOKEN_EXPIRED` / `INVALID_TOKEN` / `AUTHENTICATION_REQUIRED`; wrong-signature tokens handled | ✅ `TokenAndAuthorityTest` |

### Known gaps

| Area | Status | Notes |
|------|:------:|-------|
| Resource ACL coverage | ⚠️ | A grant extends `GET`/`PUT /{id}` for cars, clients, inquiries, reservations, sales, transactions beyond the caller's permissions (a READ grant also overrides data scopes for those records). Not in lists; delete is never ACL-granted; motorcycles and tasks are not ACL resources |
| File access by parent record | ⚠️ | `GET /files/{id}` and its metadata need only `files:read`; not checked against the record the file belongs to |

---

## Audit Logging (Cross-Cutting)

| Area | Impl Status | Impl Notes | Test Status | Test Notes |
|------|:-----------:|------------|:-----------:|------------|
| `audit_logs` table + Flyway migration (V22) | ✅ | `category`, `level`, `entity_id`, `action`, `performed_by_id`, `details`, `created_at` | N/A | |
| `AuditService` interface + `AuditServiceImpl` | ✅ | `log()` + `getAuditLogs()` with Specification filtering | ✅ | `AuditServiceImplTest` — 13 tests covering log() (happy path, null performer, CRITICAL/HIGH levels) and getAuditLogs() (filtering by category/level/action/entityId/performedById, multiple filters, pagination, empty results, null performer handling) |
| `AuditLogController` — `GET /api/v1/audit-logs` | ✅ | `@PreAuthorize` `audit-logs:read`, filterable by category/level/action/entityId/performedById | ✅ | `AuditLogControllerTest` — 9 tests covering happy path, individual filters (category/level/action/entityId/performedById), multiple filters, custom pagination, empty results |
| Audit calls in `CarServiceImpl` | ✅ | CREATE/UPDATE/MOVE → `REGULAR`; DELETE/STATUS_CHANGE → `HIGH` | ✅ | Covered in `CarServiceImplTest` |
| Audit calls in `MotorcycleServiceImpl` | ✅ | CREATE/UPDATE/MOVE → `REGULAR`; DELETE/STATUS_CHANGE → `HIGH` | ✅ | Covered in `MotorcycleServiceImplTest` |
| Audit calls in `ClientServiceImpl` | ✅ | CREATE/UPDATE → `REGULAR`; DELETE/STATUS_CHANGE → `HIGH` | ✅ | Covered in `ClientServiceImplTest` |
| Audit calls in `EmployeeServiceImpl` | ✅ | All writes → `CRITICAL` (security-sensitive) | ✅ | Covered in `EmployeeServiceImplTest` |
| Audit calls in `ReservationServiceImpl` | ✅ | CREATE/UPDATE/DEPOSIT → `REGULAR`; DELETE/STATUS_CHANGE/CANCEL/CONVERT_TO_SALE → `HIGH` (CONVERT_TO_SALE upgraded to `CRITICAL` per financial operation) | ✅ | Covered in `ReservationServiceImplTest` |
| Audit calls in `SaleServiceImpl` | ✅ | CREATE/DELETE → `CRITICAL`; UPDATE → `HIGH` | ✅ | Covered in `SaleServiceImplTest` |
| Audit calls in `FinancialTransactionServiceImpl` | ✅ | All writes → `CRITICAL` (financial operations) | ✅ | Covered in `FinancialTransactionServiceImplTest` |
| Audit calls in `InquiryServiceImpl` | ✅ | CREATE/UPDATE → `REGULAR`; DELETE/STATUS_CHANGE/ASSIGN/CONVERT_TO_RESERVATION → `HIGH` | ✅ | Covered in `InquiryServiceImplTest` |
| Audit calls in `TaskServiceImpl` | ✅ | CREATE/UPDATE/STATUS_CHANGE → `REGULAR`; DELETE → `HIGH` | ✅ | Covered in `TaskServiceImplTest` |
| Audit calls in `EventServiceImpl` | ✅ | CREATE/UPDATE → `REGULAR`; DELETE → `HIGH` | ✅ | Covered in `EventServiceImplTest` |
| Audit calls in all other service impls | ✅ | RBAC services: `RoleServiceImpl` (all writes → `CRITICAL`), `EmployeePermissionServiceImpl` (grants/revokes → `CRITICAL`), `DataScopeServiceImpl` (all writes → `CRITICAL`), `ResourceACLServiceImpl` (all writes → `CRITICAL`, `AuditCategory.SYSTEM`); `NotificationServiceImpl` (CREATE_EVENT/CREATE_JOB/MARK_AS_READ/MARK_ALL_AS_READ → `REGULAR`, `AuditCategory.SYSTEM`) | ✅ | Covered in RoleServiceImplTest, PermissionServiceImplTest, DataScopeServiceImplTest, ResourceACLServiceImplTest, NotificationServiceImplTest |
