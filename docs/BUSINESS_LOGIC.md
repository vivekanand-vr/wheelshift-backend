# WheelShift Pro — Business Logic Specification

**Version:** 1.1  
**Last Updated:** December 5, 2026  
**Status:** Living Document — update as features are implemented or revised

---

## Table of Contents

1. [Overview](#overview)
2. [Notation & Conventions](#notation--conventions)
3. [Vehicle Management — Cars](#1-vehicle-management--cars)
4. [Vehicle Management — Motorcycles](#2-vehicle-management--motorcycles)
5. [Vehicle Model Catalog](#3-vehicle-model-catalog)
6. [Vehicle Inspections](#4-vehicle-inspections)
7. [Vehicle Movements](#5-vehicle-movements)
8. [Storage Location Management](#6-storage-location-management)
9. [Client Management](#7-client-management)
10. [Employee Management](#8-employee-management)
11. [Inquiry Management (Leads)](#9-inquiry-management-leads)
12. [Reservation Management](#10-reservation-management)
13. [Sales Processing](#11-sales-processing)
14. [Financial Transactions](#12-financial-transactions)
15. [Task Management](#13-task-management)
16. [Event Management](#14-event-management)
17. [File Management](#15-file-management)
18. [RBAC Administration](#16-rbac-administration)
19. [Notification System](#17-notification-system)
20. [Status Transition Rules](#status-transition-rules)
21. [Cross-Cutting Rules](#cross-cutting-rules)

---

## Overview

This document defines all business rules, workflows, side effects, validations, and role-based access control that must be enforced throughout the WheelShift Pro backend. Each section covers a domain and lists every meaningful lifecycle event — what must happen when it is triggered, what is blocked, and who is authorized.

**Both cars and motorcycles share the same business logic patterns.** Where the two differ, they are documented separately.

---

## Notation & Conventions

| Symbol | Meaning |
|--------|---------|
| ✅ **MUST** | Required business logic — must be implemented |
| ⚠️ **SHOULD** | Strongly recommended — implement unless explicitly excluded |
| 🔔 **NOTIFY** | Trigger a notification event |
| 📝 **AUDIT** | Write an audit log entry |
| 🔒 **GUARD** | Security / authorization check |
| ❌ **BLOCK** | Operation must be rejected with an error |

**Roles used throughout this document:**

| Short Name | Full Role | Description |
|------------|-----------|-------------|
| `SA` | SUPER_ADMIN | Unrestricted access |
| `AD` | ADMIN | Administrative operations |
| `SM` | STORE_MANAGER | Inventory and storage |
| `SL` | SALES | Sales and inquiries |
| `IN` | INSPECTOR | Inspections only |
| `FI` | FINANCE | Financial records |

**"Who can perform"** lists mirror the `@PreAuthorize` rules on the controllers. Where the code differs from the original specification, the code is documented and the difference is noted.

**API conventions referenced in this document:**
- All endpoints live under `/api/v1`. Successful responses use the `ApiResponse` envelope `{ success, message, data, timestamp }`; deletes and pure actions return **200** with `ApiResponse<Void>` (never 204). Errors use the RFC-7807-style `ErrorResponse` (`type, title, status, detail, instance, code, timestamp, errors[]`).
- Business-rule violations (`BusinessException`) return **409** with a `code` (e.g. `INVALID_STATUS_TRANSITION`); `@Valid` body failures return **422**; malformed JSON / bad enum or date values return **400 `MALFORMED_REQUEST`**; missing role returns **403**; a record outside the caller's data scope returns **403 `DATA_SCOPE_DENIED`** (see Cross-Cutting Rules).
- Action endpoints (status change, move, assign, deposit, conversions) take a **JSON body**. The old query parameters are still accepted but deprecated; the body wins when both are present.
- Timestamps are UTC ISO-8601 with `Z` (e.g. `2026-12-04T10:15:30Z`).
- Detail endpoints for cars, motorcycles, inquiries, reservations and tasks return an `allowedActions` array computed from the record status, the caller's roles and (for tasks) the assignee. A record shared with `WRITE` adds `EDIT`; clients, sales and financial transactions advertise only `EDIT`. The rules below are what that array advertises.

---

## 1. Vehicle Management — Cars

### 1.1 Add a New Car

**Triggered by:** `POST /api/v1/cars`

**Who can perform:** `SA`, `AD`, `SM`

**Validations:**
- ✅ **MUST** — VIN number must be globally unique across all cars
- ✅ **MUST** — Registration number must be globally unique if provided
- ✅ **MUST** — `carModelId` must reference an existing, valid car model
- ✅ **MUST** — If `storageLocationId` is provided, the location must exist and have available capacity (`currentCarCount + currentMotorcycleCount < totalCapacity`)
- ✅ **MUST** — `purchasePrice` must be greater than 0
- ⚠️ **SHOULD** — `sellingPrice` should be greater than `purchasePrice`
- ✅ **MUST** — `description` must not exceed 600 characters if provided

**Side Effects (all must execute within the same transaction):**
1. ✅ Car record is persisted with status `AVAILABLE` by default
2. ✅ **Storage Location Count** — `storageLocation.currentCarCount` is incremented by 1
3. ⚠️ **Purchase Financial Transaction** — A `FinancialTransaction` of type `PURCHASE` should be automatically created with `amount = purchasePrice`, linked to the new car
4. 🔔 **Notify Store Manager** — Notification event `VEHICLE_ADDED` should be dispatched to all employees with the `SM` role at the target storage location — ❌ *not implemented yet*
5. 🔔 **Notify Admin** — `VEHICLE_ADDED` notification should be sent to `AD` roles for visibility — ❌ *not implemented yet*
6. 📝 **Audit Log** — Entry: `{actorId} created car {carId} (VIN: {vin}) and assigned to location {locationId}`
7. ⚠️ **Cache Invalidation** — Clear inventory cache keys for cars and the affected storage location

**Error Responses:**
- `409 DUPLICATE_VIN` — VIN already exists
- `404 CAR_MODEL_NOT_FOUND` — Invalid car model ID
- `404 LOCATION_NOT_FOUND` — Invalid storage location ID
- `409 LOCATION_FULL` — Storage location at capacity

---

### 1.2 Update a Car

**Triggered by:** `PUT /api/v1/cars/{id}`

**Who can perform:** `SA`, `AD`, `SM`

**Validations:**
- ✅ **MUST** — Car must exist
- ✅ **MUST** — If VIN is changed, the new VIN must be globally unique
- ✅ **MUST** — If `carModelId` is changed, the new model must exist
- ✅ **MUST** — If `storageLocationId` is changed, use the **Move Car** logic (BL 1.5), not a direct update
- ✅ **MUST** — Status changes must follow the allowed transition rules (see [Status Transitions](#status-transition-rules))
- ❌ **BLOCK** — Cannot change `purchasePrice` if a sale has already been recorded for this car

**Side Effects:**
1. ✅ Car record is updated
2. 📝 **Audit Log** — Entry: `{actorId} updated car {carId}` with the list of changed fields
3. ⚠️ **Cache Invalidation** — Clear car detail cache and inventory list cache

---

### 1.3 Delete a Car

**Triggered by:** `DELETE /api/v1/cars/{id}`

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — Car must exist
- ❌ **BLOCK** — Cannot delete a car with status `RESERVED` (an active reservation exists)
- ❌ **BLOCK** — Cannot delete a car with status `SOLD` (sale record exists)
- ❌ **BLOCK** — Cannot delete if any `FinancialTransaction` is linked to this car
- ⚠️ **SHOULD** — Warn if pending inspections are linked to this car

**Side Effects:**
1. ✅ Car record is permanently deleted
2. ✅ **Storage Location Count** — `storageLocation.currentCarCount` is decremented by 1 (if car had a location)
3. 📝 **Audit Log** — Entry: `{actorId} deleted car {carId} (VIN: {vin})`
4. ⚠️ **Cache Invalidation** — Clear all related cache keys

---

### 1.4 Update Car Status

**Triggered by:** `PUT /api/v1/cars/{id}/status` with body `{ "status": "MAINTENANCE" }`

**Who can perform:** `SA`, `AD`, `SM`

Car statuses are `AVAILABLE`, `RESERVED`, `SOLD`, `MAINTENANCE` (there is no `UNDER_INSPECTION` or `IN_TRANSIT`).

| Status Change | How |
|---------------|-----|
| `AVAILABLE` ⇄ `MAINTENANCE` | Manual, via this endpoint (the only manual changes advertised in `allowedActions`) |
| `AVAILABLE` → `RESERVED` | Via Reservation creation (BL 10.1) or inquiry conversion (BL 9.4) |
| `RESERVED` → `AVAILABLE` | Via Reservation cancel / expiry (BL 10.2, 10.3) |
| `RESERVED` / `AVAILABLE` → `SOLD` | Via Sale creation (BL 11.1) or reservation conversion (BL 10.5) |
| Any → `SOLD` | ❌ BLOCKED on this endpoint — `409 INVALID_STATUS_TRANSITION` |
| `SOLD` → any | ❌ BLOCKED — `409 INVALID_STATUS_TRANSITION` |
| `MAINTENANCE` → `RESERVED` | ❌ BLOCKED — `409 INVALID_STATUS_TRANSITION` |

> **Implementation note:** the service only blocks the three transitions marked ❌. It does not reject a manual `AVAILABLE` → `RESERVED` or `RESERVED` → `AVAILABLE` sent directly to this endpoint; clients should rely on `allowedActions`, which only offers `AVAILABLE` ⇄ `MAINTENANCE`.

**Side Effects:**
1. ✅ Car status is updated
2. 📝 **Audit Log** — Entry: `{actorId} changed car {carId} status from {old} to {new}`
3. ⚠️ **Cache Invalidation** — Clear car detail and list caches

---

### 1.5 Move Car to Location

**Triggered by:** `POST /api/v1/cars/{id}/move` with body `{ "locationId": 3 }` (the `?locationId=` query parameter is deprecated)

**Who can perform:** `SA`, `AD`, `SM`

**Validations:**
- ✅ **MUST** — Car must exist
- ✅ **MUST** — Target location must exist
- ✅ **MUST** — Target location must have available capacity
- ✅ **BLOCK** — Cannot move a car with status `SOLD` (`409 INVALID_VEHICLE_STATUS`; motorcycles: `SOLD` or `EXPORTED`)
- ✅ Moving a vehicle to the location it is already at is a no-op (no capacity needed, no movement record)
- ⚠️ **SHOULD** — Warn if moving a car that is `RESERVED`

**Storage counts:** `currentCarCount` / `currentMotorcycleCount` always equal the vehicles in stock at the location: every status except `SOLD` (and `EXPORTED` for motorcycles). All create, move, delete, sale, sale-delete and motorcycle `EXPORTED` status changes go through `StorageLocationOccupancy`; there are no database triggers. V30 recounted existing data.

**Side Effects:**
1. ✅ `car.storageLocation` is updated to the new location
2. ✅ **Old Location** — `oldLocation.currentCarCount` is decremented by 1
3. ✅ **New Location** — `newLocation.currentCarCount` is incremented by 1
4. ✅ **Movement Record** — A `CarMovement` record is created with `fromLocation`, `toLocation`, `movedAt`, and `movedByEmployeeId`
5. 🔔 **Notify Store Manager** of both old and new locations — ❌ *not implemented yet*
6. 📝 **Audit Log** — Entry: `{actorId} moved car {carId} from location {fromId} to location {toId}`
7. ⚠️ **Cache Invalidation** — Clear car cache and both affected location caches

---

## 2. Vehicle Management — Motorcycles

All business logic mirrors the car section (1.1–1.5) with the following differences:

### Key Differences from Cars

| Rule | Cars | Motorcycles |
|------|------|-------------|
| Storage count field | `currentCarCount` | `currentMotorcycleCount` |
| Additional uniqueness check | VIN only | VIN + Registration Number (both must be unique) |
| Extra fields to validate | — | `engineNumber`, `chassisNumber`, `insuranceExpiryDate`, `pollutionCertificateExpiry` |
| Status blocker on delete | `RESERVED`, `SOLD` | `RESERVED`, `SOLD` |
| Movement record entity | `CarMovement` | `MotorcycleMovement` |
| Reservations / sales | `carId`, `409 CAR_NOT_AVAILABLE` / `CAR_ALREADY_SOLD` | `motorcycleId`, `409 MOTORCYCLE_NOT_AVAILABLE` / `MOTORCYCLE_ALREADY_SOLD`; `currentMotorcycleCount` is maintained by the service exactly like `currentCarCount` (`StorageLocationOccupancy`) |
| Data scope / ACL | `LOCATION` scope and per-record ACLs apply | `LOCATION` scope applies (also to counts, total value and average price); motorcycles are not an ACL resource type |
| Statuses | `AVAILABLE`, `RESERVED`, `SOLD`, `MAINTENANCE` | `AVAILABLE`, `RESERVED`, `SOLD`, `MAINTENANCE`, `INSPECTION_PENDING`, `ON_HOLD`, `DAMAGED`, `TRANSFER_PENDING`, `EXPORTED` |
| Manual status changes (`PUT /motorcycles/{id}/status {status}`) | `AVAILABLE` ⇄ `MAINTENANCE` | Any non-`RESERVED`/`SOLD` status; `RESERVED`/`SOLD` only via workflows |

### 2.1 Add a New Motorcycle

**Who can perform:** `SA`, `AD`, `SM`

**Additional Validations:**
- ✅ **MUST** — `registrationNumber` must be globally unique across all motorcycles (if provided)
- ⚠️ **SHOULD** — Warn when `insuranceExpiryDate` is within 30 days of today
- ⚠️ **SHOULD** — Warn when `pollutionCertificateExpiry` is within 30 days of today

**Side Effects** (same as 1.1, plus):
1. ⚠️ **Attention Alert** — If motorcycle has `isAccidental = true` or `requiresRepair = true`, create a notification to assign an inspection
2. All other side effects are identical to car addition (financial transaction, storage count, notifications, audit log)

---

## 3. Vehicle Model Catalog

### 3.1 Create a Car/Motorcycle Model

**Triggered by:** `POST /api/v1/car-models` or `POST /api/v1/motorcycle-models`

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — The combination of `make + model + variant` must be unique
- ✅ **MUST** — `exShowroomPrice` must be positive if provided

**Side Effects:**
1. ✅ Model record is persisted
2. 📝 **Audit Log** — Entry: `{actorId} created model {make} {model} {variant}`

---

### 3.2 Delete a Car/Motorcycle Model

**Who can perform:** `SA`, `AD`

**Validations:**
- ❌ **BLOCK** — Cannot delete a model if any vehicle (`Car` or `Motorcycle`) references it
  - Error: `409 MODEL_HAS_VEHICLES`

---

## 4. Vehicle Inspections

### 4.1 Create an Inspection

**Triggered by:** `POST /api/v1/car-inspections` or `POST /api/v1/motorcycle-inspections`

**Who can perform:** `SA`, `AD`, `IN`, `SM`

**Validations:**
- ✅ **MUST** — Target vehicle must exist
- ✅ **MUST** — `inspectorId` must reference a valid employee (motorcycles only; cars use `inspectorName` text field)
- ✅ **MUST** — `inspectionDate` cannot be a future date

**Side Effects:**
1. ✅ Inspection record is persisted
2. ⚠️ **Vehicle Status Update** — If the inspection fails, the vehicle should be moved to `MAINTENANCE` (motorcycles may use `INSPECTION_PENDING` / `DAMAGED`); if it passes, optionally revert to `AVAILABLE`. *Not implemented: the inspection services currently do not change vehicle status.*
3. ⚠️ **Repair Task Creation** — If `requiresRepair = true`, automatically create a `Task` with title `"Repair required for {vehicle}"`, priority `HIGH`, and assign it to the inspector or store manager
4. 🔔 **Notify Store Manager** with inspection result (pass/fail, estimated repair cost) — ✅ *implemented for failed inspections only* (`INSPECTION_FAILED` to the active store managers)
5. 🔔 **Notify Admin** if inspection fails or accident history is recorded — ❌ *not implemented yet* (store managers are notified)
6. 📝 **Audit Log** — Entry: `{inspectorId} completed inspection {inspectionId} for vehicle {vehicleId} — Result: {pass/fail}`
7. ⚠️ **Cache Invalidation** — Clear vehicle detail cache

---

### 4.2 Update an Inspection

**Who can perform:** `SA`, `AD`, `IN`

**Validations:**
- ✅ **MUST** — Inspection record must exist
- ❌ **BLOCK** — Should not allow modifying `inspectionDate` to a future date

**Side Effects:**
1. ✅ Inspection record is updated
2. ⚠️ Re-evaluate vehicle status if pass/fail result changes
3. 📝 **Audit Log**

---

### 4.3 Delete an Inspection

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — Inspection must exist
- ⚠️ **SHOULD** — Warn if deleting the only inspection for a vehicle

---

## 5. Vehicle Movements

### 5.1 Record a Movement

Movement records are automatically created by the **Move Car** (`BL 1.5`) and **Move Motorcycle** operations. They should not be created manually via API.

**Movement history:** `GET /api/v1/cars/{id}/movements` and `GET /api/v1/motorcycles/{id}/movements` return a paged list (`PageResponse<VehicleMovementResponse>`, newest first) with from/to location, moved-by employee and, for motorcycles, notes.

**Who can view movement history:** any authenticated employee (the spec originally proposed `SA`, `AD`, `SM`, `IN`; the endpoints use `isAuthenticated()`)

**Validations on auto-creation:**
- ✅ **MUST** — `fromLocation` can be null (vehicle had no previous location)
- ✅ **MUST** — `toLocation` must not be null
- ✅ **MUST** — `movedAt` is always set to the current system timestamp
- ✅ **MUST** — `movedByEmployeeId` is set to the authenticated employee performing the move

---

## 6. Storage Location Management

### 6.1 Create a Storage Location

**Triggered by:** `POST /api/v1/storage-locations`

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — `name` must be unique across all storage locations
- ✅ **MUST** — `totalCapacity` must be at least 1
- ✅ **MUST** — `currentCarCount` and `currentMotorcycleCount` initialize to 0

**Side Effects:**
1. ✅ Location record is persisted with `currentCarCount = 0` and `currentMotorcycleCount = 0`
2. 📝 **Audit Log**

---

### 6.2 Update a Storage Location

**Who can perform:** `SA`, `AD`, `SM`

**Validations:**
- ✅ **MUST** — Location must exist
- ❌ **BLOCK** — `totalCapacity` cannot be reduced below the current total vehicle count (`currentCarCount + currentMotorcycleCount`)
  - Error: `409 CAPACITY_BELOW_CURRENT_COUNT`

**Side Effects:**
1. ✅ Location record is updated
2. 🔔 **Notify Store Manager** if capacity is being reduced (warn about tight space) — ❌ *not implemented yet*
3. 📝 **Audit Log**

---

### 6.3 Delete a Storage Location

**Who can perform:** `SA`, `AD`

**Validations:**
- ❌ **BLOCK** — Cannot delete a location that currently has vehicles (`currentCarCount + currentMotorcycleCount > 0`)
  - Error: `409 LOCATION_HAS_VEHICLES`

---

### 6.4 Capacity Threshold Alerts

**Business Rule (automated):**
- 🔔 **At 80% capacity** — Send a notification to `SM` and `AD` that the location is nearing full — ✅ *implemented* (`StorageLocationCapacityScheduler`, once per threshold crossing)
- 🔔 **At 100% capacity** — Send a notification to `SM` and `AD` that the location is full and no new vehicles can be assigned — ✅ *implemented* (`StorageLocationCapacityScheduler`, once per threshold crossing)

These alerts trigger whenever `currentCarCount` or `currentMotorcycleCount` is updated.

---

## 7. Client Management

### 7.1 Create a Client

**Triggered by:** `POST /api/v1/clients`

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — `email` must be globally unique
- ✅ **MUST** — `phone` should be validated for format
- ✅ **MUST** — A new client starts with `status = ACTIVE`, `totalPurchases = 0`

**Side Effects:**
1. ✅ Client record is persisted
2. 📝 **Audit Log**

---

### 7.2 Update a Client

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — Client must exist
- ✅ **MUST** — If email is changed, the new email must be unique

---

### 7.3 Delete a Client

**Who can perform:** `SA`, `AD`

**Validations:**
- ⚠️ **SHOULD** — Warn (or block) if the client has open inquiries or active reservations
- ⚠️ **SHOULD** — Prefer deactivating (setting `status = INACTIVE`) over hard deletion to preserve historical sales data

**Side Effects:**
1. ✅ Client record is deleted or deactivated
2. 📝 **Audit Log**

---

### 7.4 Increment Client Purchase Count

**Triggered automatically when:** A sale is completed for this client

**Who triggers:** Internal — called by `SaleService`, not via direct API

**Side Effects:**
1. ✅ `client.totalPurchases` is incremented by 1
2. ✅ `client.lastPurchase` is set to today's date

---

## 8. Employee Management

### 8.1 Create an Employee

**Triggered by:** `POST /api/v1/employees`

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — `email` must be globally unique
- ✅ **MUST** — `password` must be BCrypt-hashed before storage — **never stored in plain text**
- ✅ **MUST** — Employee starts with `status = ACTIVE`
- ⚠️ **SHOULD** — Enforce a minimum password length (e.g., 8 characters)

**Side Effects:**
1. ✅ Employee record is persisted with hashed password
2. ⚠️ **Welcome Notification** — Send an in-app notification welcoming the new employee and prompting them to log in
3. 📝 **Audit Log** — Entry: `{actorId} created employee {employeeId} ({email})`

---

### 8.2 Assign Role to Employee

**Triggered by:** `POST /api/v1/rbac/employees/{employeeId}/roles/{roleId}` (one role per call; remove with `DELETE` on the same path)

**Who can perform:** holders of `rbac:roles:assign` (`SA`, `AD`) — only `SA` for the `SUPER_ADMIN` and `ADMIN` roles and for a `SUPER_ADMIN` target; nobody for themselves (see §16.2)

**Validations:**
- ✅ **MUST** — Employee must exist
- ✅ **MUST** — All role IDs must reference valid roles
- ❌ **BLOCK** — `403 SELF_MODIFICATION_FORBIDDEN` / `SUPER_ADMIN_PROTECTED` / `PRIVILEGED_ROLE_FORBIDDEN`; `409 ROLE_ALREADY_ASSIGNED`

**Side Effects:**
1. ✅ `EmployeeRole` join entries are created
2. 🔔 **Notify Employee** — Notify the employee that their roles have been updated — ❌ *not implemented yet*
3. 📝 **Audit Log** — Entry: `{actorId} assigned roles {roleNames} to employee {employeeId}`

---

### 8.3 Update Employee Status

**Triggered by:** `PUT /api/v1/employees/{id}/status` with body `{ "status": "SUSPENDED" }`

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — Employee must exist
- ❌ **BLOCK** — Only a SUPER_ADMIN may change a SUPER_ADMIN's status (and edit, re-password or delete a SUPER_ADMIN account) — Error: `403 SUPER_ADMIN_PROTECTED`
- ❌ **BLOCK** — The last active SUPER_ADMIN cannot be deactivated or suspended — Error: `409 LAST_SUPER_ADMIN`
- ❌ **BLOCK** — An employee cannot change their own status to `INACTIVE` or `SUSPENDED`

**Side Effects:**
1. ✅ Employee status is updated
2. ⚠️ **SUSPENDED** — Revoke all active sessions / invalidate JWT tokens for that employee. *Known gap: the JWT filter does not re-check employee status, so a deactivated or suspended employee keeps API access until their token expires (24 h). New logins are refused with `403 ACCOUNT_INACTIVE`, and SSE stream tickets are refused for inactive employees.*
3. 🔔 **Notify Employee** — Notify about status change — ❌ *not implemented yet*
4. 📝 **Audit Log**

---

### 8.4 Delete an Employee

**Who can perform:** `SA`, `AD`

**Validations:**
- ❌ **BLOCK** — Cannot delete if employee has associated `Sale` records (historical integrity)
- ❌ **BLOCK** — Cannot delete if employee has open `Task` assignments
- ❌ **BLOCK** — Cannot delete the last SUPER_ADMIN account
- ⚠️ **SHOULD** — Prefer `status = INACTIVE` over deletion for employees with any history

---

## 9. Inquiry Management (Leads)

Sections 9–11 form the sales pipeline: an inquiry (lead) is converted into a reservation, and a confirmed reservation with a paid deposit is converted into a sale.

![Sales pipeline: inquiry to reservation to sale](images/sales-pipeline.png)

**Reads** (`GET /api/v1/inquiries`, `/{id}`, `/search`, `/status/{status}`, `/client/{clientId}`, `/statistics`): `SA`, `AD`, `SL`, `SM`

### 9.1 Create an Inquiry

**Triggered by:** `POST /api/v1/inquiries`

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — `clientId` must reference a valid, active client
- ✅ **MUST** — If `carId` is provided, the car must exist
- ✅ **MUST** — If `motorcycleId` is provided, the motorcycle must exist
- ✅ **MUST** — Only one of `carId` or `motorcycleId` should be set; `vehicleType` discriminator must match
- ✅ **MUST** — Inquiry starts with `status = OPEN`
- ✅ **MUST** — If `assignedEmployeeId` is set, the employee must exist (`404`); it can also be changed on update
- Optional `followUpDate` (date): when the client should be contacted next. The sales dashboard counts it, and `GET /inquiries/search?followUpBy=` lists open leads due by a day

**Side Effects:**
1. ✅ Inquiry record is persisted
2. 🔔 **Notify Assigned Employee** — If `assignedEmployeeId` is set, notify that employee that a new inquiry has been assigned to them — ✅ *implemented* (`INQUIRY_ASSIGNED`)
3. 🔔 **Notify Sales Team** — Send a `INQUIRY_RECEIVED` notification to all employees with the `SL` role (if no specific assignment) — ❌ *not implemented yet*
4. 📝 **Audit Log** — Entry: `{actorId} created inquiry {inquiryId} for client {clientId}`

---

### 9.2 Assign Inquiry to Employee

**Triggered by:** `PUT /api/v1/inquiries/{id}/assign` with body `{ "employeeId": 7 }`

**Who can perform:** `SA`, `AD`, `SL` (can self-assign or reassign within team)

**Side Effects:**
1. ✅ `inquiry.assignedEmployeeId` is updated
2. 🔔 **Notify Newly Assigned Employee** — `INQUIRY_ASSIGNED` notification — ✅ *implemented*
3. 🔔 **Notify Previously Assigned Employee** if the inquiry is being reassigned — ❌ *not implemented yet*
4. 📝 **Audit Log** — Entry: `{actorId} assigned inquiry {inquiryId} to employee {employeeId}`

---

### 9.3 Update Inquiry Status

**Triggered by:** `PUT /api/v1/inquiries/{id}/status` with body `{ "status": "IN_PROGRESS" }`

**Who can perform:** `SA`, `AD`, `SL`

**Allowed Transitions** (enforced by `InquiryServiceImpl`):
```
OPEN → IN_PROGRESS → RESPONDED → CLOSED
OPEN → CLOSED
IN_PROGRESS → CLOSED
```
`CLOSED` is terminal. Any other transition → `409 INVALID_STATUS_TRANSITION`.

**Side Effects:**
1. ✅ Status is updated; moving to `RESPONDED` requires `response` text (otherwise `409 RESPONSE_REQUIRED`), and `responseDate` is set
2. 📝 **Audit Log**

---

### 9.4 Convert Inquiry to Reservation

**Triggered by:** `POST /api/v1/inquiries/{id}/convert-to-reservation` with body `{ "depositAmount": 5000, "expiryDate": "2026-12-11T10:00:00Z", "notes": "…" }` (`expiryDate` and `notes` optional)

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — Inquiry must be in `OPEN` or `IN_PROGRESS` status (`409 INVALID_INQUIRY_STATUS`)
- ✅ **MUST** — The inquiry must reference a vehicle (car **or** motorcycle); the vehicle is taken from the inquiry (`409 NO_VEHICLE_ASSOCIATED`)
- ✅ **MUST** — The vehicle must be `AVAILABLE` (`409 VEHICLE_NOT_AVAILABLE`)
- ✅ **MUST** — A valid deposit amount must be provided (`409 INVALID_DEPOSIT_AMOUNT`)
- `expiryDate` defaults to 7 days from now when omitted

**Side Effects:**
1. ✅ `Reservation` is created (see BL 10.1) and returned as `ReservationResponse`
2. ✅ Inquiry status changes to `IN_PROGRESS`
3. 📝 **Audit Log**

---

### 9.5 Delete an Inquiry

**Who can perform:** `SA`, `AD`

**Validations:**
- ⚠️ **SHOULD** — Block deletion of `CLOSED` inquiries that led to a sale (data integrity)

---

## 10. Reservation Management

**Reads** (`GET /api/v1/reservations`, `/{id}`, `/status/{status}`, `/client/{clientId}`, `/active`, `/expiring`): `SA`, `AD`, `SL`, `FI`

> **Vehicle rules (cars and motorcycles):** `POST /reservations` and `POST /sales` accept `carId` **XOR** `motorcycleId`; the service enforces exactly one (`409 SINGLE_VEHICLE_REQUIRED` when both are sent, `409 VEHICLE_REQUIRED` when neither). `vehicleType` (`CAR` / `MOTORCYCLE`) is set on the `Reservation` and `Sale`. Motorcycle-specific codes: `MOTORCYCLE_NOT_AVAILABLE` (reservation) and `MOTORCYCLE_ALREADY_SOLD` (sale). Inquiry → reservation and reservation → sale conversions therefore work for motorcycles too. Reservation cancel / delete / status change and the expiry scheduler release whichever vehicle is held back to `AVAILABLE`.

### 10.1 Create a Reservation

**Triggered by:** `POST /api/v1/reservations`

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — Exactly one of `carId` / `motorcycleId` (`409 SINGLE_VEHICLE_REQUIRED` / `409 VEHICLE_REQUIRED`)
- ✅ **MUST** — Vehicle must be `AVAILABLE` (status check; `409 CAR_NOT_AVAILABLE` / `409 MOTORCYCLE_NOT_AVAILABLE`)
- ✅ **MUST** — Vehicle must not already have an active (`PENDING` / `CONFIRMED`) reservation (`409 RESERVATION_EXISTS`). Earlier `CANCELLED` / `EXPIRED` reservations do not block: a vehicle may have many reservations over time but only one active one (V27 removed the old `uk_reservation_car` unique index, so reserve → cancel/expire → reserve again works for cars as well as motorcycles)
- ✅ **MUST** — A scoped employee may only reserve a vehicle and client within their data scope (`403 DATA_SCOPE_DENIED`)
- ✅ **MUST** — `clientId` must reference a valid client
- ✅ **MUST** — `expiryDate` must be in the future
- ✅ **MUST** — `depositAmount` must be ≥ 0

**Side Effects:**
1. ✅ Reservation record is persisted with `status = CONFIRMED`
2. ✅ **Vehicle Status** — Car or motorcycle status is updated to `RESERVED`; `vehicleType` is set on the reservation
3. 🔔 **Notify Client** — (Future: via email) Notify client that their reservation is confirmed — ❌ *not implemented yet* (clients have no email preferences yet)
4. 🔔 **Notify Sales Employee** — `RESERVATION_CREATED` notification to the employee who created it (or the assigned sales person) — ❌ *not implemented yet* (no creator is stored; the store managers are notified)
5. 🔔 **Notify Store Manager** — Inform that a vehicle has been reserved — ✅ *implemented* (`RESERVATION_CREATED`)
6. 📝 **Audit Log** — Entry: `{actorId} created reservation {reservationId} for vehicle {vehicleId} by client {clientId}`
7. ⚠️ **Cache Invalidation** — Clear vehicle availability cache

---

### 10.2 Cancel a Reservation

**Triggered by:** `POST /api/v1/reservations/{id}/cancel`

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — Reservation must be in `CONFIRMED` or `PENDING` status
- ❌ **BLOCK** — Cannot cancel an `EXPIRED` or already `CANCELLED` reservation (`409 INVALID_RESERVATION_STATUS`)

**Side Effects:**
1. ✅ Reservation status → `CANCELLED`
2. ✅ **Vehicle Status** — Vehicle status reverts to `AVAILABLE`
3. 🔔 **Notify Client** — Cancellation confirmation — ❌ *not implemented yet*
4. 🔔 **Notify Store Manager** — Vehicle is available again — ✅ *implemented* (`RESERVATION_CANCELLED`)
5. 📝 **Audit Log** — Entry: `{actorId} cancelled reservation {reservationId}`
6. ⚠️ **Cache Invalidation** — Clear vehicle and reservation caches

---

### 10.3 Expire Reservations (Automated)

**Triggered by:** `ReservationExpiryScheduler` (every 5 minutes by default — `reservation.expiry.check-interval-ms`, ShedLock-guarded), which delegates to `ReservationService.expireReservations()` — the only code path that expires reservations

**Logic:**
- Find all reservations where `expiryDate < NOW()` and `status = CONFIRMED or PENDING` (never `FULFILLED`)

**Side Effects (per reservation):**
1. ✅ Reservation status → `EXPIRED`
2. ✅ **Vehicle Status** — the car or motorcycle reverts to `AVAILABLE`, but only while it is still `RESERVED` (a vehicle sold or moved to maintenance meanwhile is untouched). Vehicles left `RESERVED` by the old job were repaired once by V41.
3. 🔔 **Notify Client** — Reservation has expired — ❌ *not implemented yet*
4. 🔔 **Notify Sales Employee** assigned to the inquiry (if any) — Reservation expired, follow up with client — ❌ *not implemented yet* (reservations do not link to the inquiry; store managers get `RESERVATION_EXPIRED`, and `RESERVATION_EXPIRING` 24 h before)
5. 📝 **Audit Log** — `STATUS_CHANGE` "Reservation expired (automated)" (HIGH)

---

### 10.4 Update Deposit Status

**Triggered by:** `PUT /api/v1/reservations/{id}/deposit-status` with body `{ "depositPaid": true }`

**Who can perform:** `SA`, `AD`, `SL`, `FI`

**Side Effects:**
1. ✅ `reservation.depositPaid` is updated
2. 🔔 **Notify Finance team** when deposit is marked as paid — ❌ *not implemented yet*
3. 📝 **Audit Log**

---

### 10.5 Convert Reservation to Sale

**Triggered by:** `POST /api/v1/reservations/{id}/convert-to-sale` with optional body `{ "employeeId": 7, "salePrice": 24000, "commissionRate": 3, "paymentMethod": "CASH" }`

**Who can perform:** `SA`, `AD`, `SL`

**Validations:**
- ✅ **MUST** — Reservation must be in `CONFIRMED` status (`409 INVALID_RESERVATION_STATUS`)
- ✅ **MUST** — `depositPaid` must be `true` before conversion is allowed (`409 DEPOSIT_NOT_PAID`)
- ✅ **MUST** — The selling employee must exist; `employeeId` defaults to the current employee when omitted

**Side Effects:** Identical to creating a sale (see BL 11.1) plus:
1. ✅ Sale is created with the agreed `salePrice`, `commissionRate` and `paymentMethod`, and returned as `SaleResponse`. Defaults: the vehicle's `sellingPrice`, 5 %, no payment method
2. ✅ Reservation becomes `FULFILLED` (terminal: it can no longer be cancelled, edited or expired; 409 `RESERVATION_FULFILLED`)
3. Follows all Sale creation side effects

---

## 11. Sales Processing

### 11.1 Create a Sale

**Triggered by:** `POST /api/v1/sales`

**Who can perform:** `SA`, `AD`, `SL`

**Reads** (`GET /api/v1/sales`, `/{id}`, `/client/{id}`, `/employee/{id}`, `/date-range`, `/employee/{id}/performance`): `SA`, `AD`, `SL`, `FI`. Revenue / commission totals (`/revenue/total`, `/commission/total`): `SA`, `AD`, `FI`. `/sales/employee/{id}/performance` returns an `EmployeePerformanceResponse` scoped to that employee (optional `startDate`/`endDate`).

**Validations:**
- ✅ **MUST** — Exactly one of `carId` / `motorcycleId` (`409 SINGLE_VEHICLE_REQUIRED` / `409 VEHICLE_REQUIRED`); the vehicle must exist
- ✅ **MUST** — Vehicle must NOT already have a `SOLD` status (cannot sell twice)
- ✅ **MUST** — `clientId` must reference a valid client
- ✅ **MUST** — `employeeId` (sales rep) must reference a valid, active employee
- ✅ **MUST** — `salePrice` must be greater than 0
- ✅ **MUST** — `saleDate` must not be in the future
- ⚠️ **SHOULD** — `salePrice` should not be below `vehicle.minimumPrice` (if defined); warn or block

**Side Effects (all within the same transaction):**
1. ✅ `Sale` record is persisted
2. ✅ **Commission Calculation** — `totalCommission = salePrice × commissionRate / 100`; auto-calculated and stored on the `Sale`
3. ✅ **Vehicle Status** — Vehicle status → `SOLD`
4. ✅ **Client Purchase Count** — `client.totalPurchases` is incremented by 1; `client.lastPurchase` is set to today
5. ✅ **Active Reservations** — Every active (`PENDING` / `CONFIRMED`) reservation of this vehicle is set to `FULFILLED`; same for cars and motorcycles
6. ✅ **Storage Location Count** — The sold vehicle leaves stock: `currentCarCount` or `currentMotorcycleCount` of its location is decremented by 1
7. ⚠️ **Financial Transaction** — Automatically create a `FinancialTransaction` of type `SALE` with `amount = salePrice`, linked to the sale and to the vehicle (for a motorcycle: `vehicleType = MOTORCYCLE`, description "…motorcycle VIN: …")
8. 🔔 **Notify Finance Team** — `SALE_COMPLETED` notification for recording and commission confirmation — ✅ *implemented*
9. 🔔 **Notify Admin/Store Manager** — Vehicle is sold and leaves inventory — ❌ *not implemented yet*
10. 🔔 **Notify Sales Employee** — Confirm sale and their commission amount — ✅ *implemented* (`SALE_COMPLETED` with the commission)
11. 📝 **Audit Log** — Entry: `{employeeId} completed sale {saleId} for vehicle {vehicleId} at price {salePrice}, commission {totalCommission}`
12. ⚠️ **Cache Invalidation** — Clear vehicle, sales, and inventory caches

**Error Responses:**
- `409 CAR_ALREADY_SOLD` / `409 MOTORCYCLE_ALREADY_SOLD` — Vehicle already has a SOLD status
- `409 SINGLE_VEHICLE_REQUIRED` / `409 VEHICLE_REQUIRED` — Both or neither of `carId` / `motorcycleId` supplied
- `404 CLIENT_NOT_FOUND`
- `404 EMPLOYEE_NOT_FOUND`
- `409 INVALID_SALE_PRICE` / `409 INVALID_SALE_DATE` — Non-positive price or future sale date
- `400 PRICE_BELOW_MINIMUM` — *Proposed; no minimum-price check is implemented yet*

---

### 11.2 Update a Sale

**Who can perform:** `SA`, `AD`

**Validations:**
- ✅ **MUST** — Sale must exist
- ❌ **BLOCK** — Changing `carId` or `motorcycleId` is not permitted once a sale is recorded (`409 IMMUTABLE_VEHICLE`)
- ⚠️ **SHOULD** — Changing `salePrice` after the fact should require `AD` or `SA` approval and trigger re-calculation of `totalCommission`
- 📝 **AUDIT** — Any price change must be logged with old and new values

---

### 11.3 Delete a Sale

**Who can perform:** `SA` only

**Validations:**
- ✅ **MUST** — Sale must exist
- ⚠️ **SHOULD** — Deleting a sale should revert the vehicle status to `AVAILABLE`
- ⚠️ **SHOULD** — Deleting a sale should decrement `client.totalPurchases`
- ✅ **MUST** — Blocked (`409 HAS_FINANCIAL_TRANSACTIONS`) only if a non-`SALE` ledger row for the vehicle has a `transactionDate` on or after the sale's `saleDate` (e.g. a `REFUND` or `FEE` recorded after the sale). Earlier history (`PURCHASE`, `REPAIR`, a `DEPOSIT` before the sale) does not block. Works for car and motorcycle sales alike

**Side Effects:**
1. ✅ Sale is deleted, together with the vehicle's `SALE` ledger row(s) auto-created for it. The reservations the sale fulfilled (`FULFILLED`) are set to `CANCELLED`, so the vehicle can be reserved again
2. ✅ Vehicle status reverts to `AVAILABLE` and the vehicle takes its slot at its storage location again (`409 LOCATION_FULL` if the location filled up since the sale; the sale is then kept)
3. ✅ `client.totalPurchases` is decremented
4. 📝 **Audit Log** — Entry: `{actorId} deleted sale {saleId}` with justification required

---

## 12. Financial Transactions

### 12.1 Create a Financial Transaction

**Triggered by:** `POST /api/v1/financial-transactions` (manual) or auto-created by business events

**Who can perform:** `SA`, `AD`, `FI`

**Auto-Created Events:**
| Trigger | Transaction Type | Amount |
|---------|-----------------|--------|
| Car/Motorcycle added | `PURCHASE` | `purchasePrice` |
| Sale completed | `SALE` | `salePrice` |
| Inspection with repair cost | `REPAIR` | `estimatedRepairCost` |

**Validations:**
- ✅ **MUST** — `amount` must be greater than 0
- ✅ **MUST** — `transactionDate` must not be in the future
- ✅ **MUST** — `transactionType` must be a valid enum value
- ✅ **MUST** — At most one of `carId` / `motorcycleId` (`409 MULTIPLE_VEHICLES`), and the vehicle must exist. Without a vehicle (rent, salaries, other overheads) `vehicleType` is empty too (V43). The rule lives in the service layer (MySQL cannot add the CHECK constraint)
- Reads (`GET /api/v1/financial-transactions/**`, including `/summary`): `SA`, `AD`, `FI`. `/summary` returns `FinancialSummaryResponse` (`totalsByType`, `salesByPaymentMethod` taken from sales, `transactionCount`)
- Every row has an optional `paymentMethod` (V37); it can be filtered by it

**Side Effects:**
1. ✅ Transaction record is persisted
2. 📝 **Audit Log** — Entry: `{actorId} created transaction {transactionId} of type {type} for amount {amount}`
3. ⚠️ **Cache Invalidation** — Clear financial summary caches

---

### 12.2 Update a Financial Transaction

**Who can perform:** `SA`, `FI`

**Validations:**
- ✅ **MUST** — Transaction must exist
- ❌ **BLOCK** — Auto-created transactions (type `SALE`) should not be freely editable; require `SA` authorization

---

### 12.3 Delete a Financial Transaction

**Who can perform:** `SA` only

**Validations:**
- ✅ **MUST** — Transaction must exist
- 📝 **AUDIT** — Mandatory audit entry with justification

---

## 13. Task Management

### 13.1 Create a Task

**Triggered by:** `POST /api/v1/tasks`

**Who can perform:** Any authenticated employee (`isAuthenticated()`). The spec intends `SA`, `AD`, `SM` to create and assign to others and other roles to create for themselves; that distinction is not enforced in code. Reassignment afterwards (`PUT /api/v1/tasks/{id}/assign {"employeeId": 7}`) is limited to `SA`, `AD`, `SM`.

**Validations:**
- ✅ **MUST** — `title` is required and must not exceed 128 characters
- ✅ **MUST** — If `assigneeId` is provided, the employee must exist and be `ACTIVE`
- ✅ **MUST** — Task starts with `status = TODO` by default
- ✅ **MUST** — `priority` defaults to `MEDIUM` if not specified
- ⚠️ **SHOULD** — `dueDate` must be in the future if provided

**Side Effects:**
1. ✅ Task record is persisted
2. 🔔 **Notify Assigned Employee** — `TASK_ASSIGNED` notification with task details and due date — ✅ *implemented*
3. 📝 **Audit Log** — Entry: `{actorId} created task {taskId} assigned to {assigneeId}`

---

### 13.2 Update Task Status

**Triggered by:** `PUT /api/v1/tasks/{id}/status` with body `{ "status": "IN_PROGRESS" }`

**Who can perform:**

| Status Change | Allowed Roles |
|---------------|---------------|
| `TODO` → `IN_PROGRESS` | Task assignee, `AD`, `SM`, `SA` |
| `IN_PROGRESS` → `REVIEW` | Task assignee, `AD`, `SM`, `SA` |
| `REVIEW` → `DONE` | `AD`, `SM`, `SA` (not the assignee themselves) |
| `REVIEW` → `IN_PROGRESS` | `AD`, `SM`, `SA` (send back for rework) |
| Any → `DONE` | `AD`, `SM`, `SA` |

> **Enforced server-side** (`TaskTransitions`, the same table `allowedActions` advertises): a task manager (holds `tasks:assign` — `SA`/`AD`/`SM` by default) may move a task to any status; the assignee only `TODO → IN_PROGRESS → REVIEW`; anyone else gets `403 TASK_TRANSITION_NOT_ALLOWED`. A `status` sent to `PUT /tasks/{id}` goes through the same check. Omitting `assigneeId` there keeps the assignee; `DELETE /tasks/{id}/assignee` unassigns.

**Side Effects:**
1. ✅ Task status is updated
2. 🔔 **Notify Assignee** when status is moved to `REVIEW` (awaiting review) — `TASK_IN_REVIEW`, also to the task creator (the reviewer); nobody is notified about their own change — ✅ *implemented*
3. 🔔 **Notify Task Creator** when status moves to `DONE` — `TASK_COMPLETED` (`tasks.created_by_id`; tasks created before V32 have no creator) — ✅ *implemented*
4. 📝 **Audit Log**

---

### 13.3 Overdue Task Detection (Automated)

**Triggered by:** Scheduled job (e.g., runs daily)

**Logic:** Find tasks where `dueDate < NOW()` and `status != DONE`

**Side Effects:**
1. 🔔 **Notify Assignee** — `TASK_OVERDUE` notification — ✅ *implemented* (`OverdueTaskScheduler`, active employees only)
2. 🔔 **Notify Admin/Manager** — Overdue task alert with employee name and due date — ✅ *implemented*

---

### 13.4 Delete a Task

**Who can perform:** `SA`, `AD`, `SM`

**Validations:**
- ❌ **BLOCK** — Cannot delete a `DONE` task (`409 TASK_DONE_CANNOT_DELETE`). The spec only intends to block `DONE` tasks linked to an inspection or sale, but tasks have no such links yet, so all `DONE` tasks are protected.

---

### 13.5 Task Board

**Triggered by:** `GET /api/v1/tasks/board?assigneeId=&priority=&columnLimit=100&doneLimit=20`

Returns a `TaskBoardResponse` with one column per status (`TODO`, `IN_PROGRESS`, `REVIEW`, `DONE`), per-column totals and the applied limits. `GET /api/v1/tasks/statistics` (`SA`, `AD`, `SM`) returns `TaskStatisticsResponse`.

---

## 14. Event Management

### 14.1 Create an Event

**Triggered by:** `POST /api/v1/events` (update: `PUT /api/v1/events/{id}`, delete: `DELETE /api/v1/events/{id}`)

**Who can perform:** `SA`, `AD`, `SM`, `SL` (create / update / delete). Reads are open to any authenticated employee.

**Validations:**
- ✅ **MUST** — `type` and `startTime` are required
- ✅ **MUST** — `endTime` must be after `startTime` (`409 INVALID_END_TIME`)
- A vehicle is optional: meetings and other appointments need none
- ✅ **MUST** — If `carId` is set, the car must exist; same for `motorcycleId`
- ✅ **MUST** — Only one of `carId` or `motorcycleId` should be linked per event (`409 MULTIPLE_VEHICLES`)
- ✅ **MUST** — If `clientId` is set, the client must exist (`404`)
- ✅ **MUST** — `attendeeIds` holds at most 50 employee IDs, all of which must exist (`404` listing the missing IDs)
- ✅ **MUST** — `location` ≤ 255 characters, `notes` ≤ 2000 characters

**Side Effects:**
1. ✅ Event record is persisted
2. 🔔 **Notify Participants** — *Proposed; not implemented (no notification is sent to the client or attendees on create)*
3. ✅ **No status change** — an event never reserves the vehicle. Until V44 a `TEST_DRIVE` event set its car to `RESERVED` and nothing released it; V44 set those cars back to `AVAILABLE`
4. 📝 **Audit Log**

---

### 14.1a Client, Attendees, Location and Notes

Since migration V26 an event can carry:

| Field (request) | Response | Storage | Rules |
|-----------------|----------|---------|-------|
| `clientId` | `clientId`, `clientName` | `events.client_id` (FK, `ON DELETE SET NULL`) | Deleting a client never fails because of past appointments; the event keeps no client |
| `attendeeIds[]` | `attendees[{id, name}]` | `event_attendees(event_id, employee_id)` | Max 50; rows are removed when the event or the employee is deleted (`ON DELETE CASCADE`) |
| `location` | `location` | `events.location` | Free text, ≤ 255 chars |
| `notes` | `notes` | `events.notes` | Free text, ≤ 2000 chars |

**On update:** a `null` field means "unchanged"; `attendeeIds: []` clears the attendee list.

**Queries:** `GET /api/v1/events/client/{clientId}` returns the client's events and `GET /api/v1/events/employee/{employeeId}` returns the events the employee attends (both previously always returned an empty page).

---

### 14.2 Event Reminders (Automated)

**Triggered by:** Scheduled job

**Logic:** Find events scheduled within the next 24 hours (and 1 hour)

**Side Effects:**
1. 🔔 **Notify the attendees** — `EVENT_REMINDER` to the event's ACTIVE attendees, once 24 h and once 1 h before the start — ✅ *implemented*. An event without attendees falls back to the ACTIVE `SM`, `AD` and `SA` employees.

---

## 15. File Management

### 15.1 Upload a File

**Triggered by:** `POST /api/v1/files/upload` (multipart field `file`); batch: `POST /api/v1/files/upload/batch`

**Who can perform:** All authenticated roles (within their domain)

**Validations:**
- ✅ **MUST** — File type must be allowed: `IMAGE`, `PDF`, `EXCEL`, `CSV`, `DOCUMENT`, `OTHER`
- ✅ **MUST** — File size must not exceed the configured maximum (`file.storage.max-file-size`, 20 MB by default; the allowed extensions, MIME types and size limit are published at `GET /api/v1/meta/file-types`)
- ✅ **MUST** — A unique UUID is generated as the file ID
- ⚠️ **SHOULD** — Virus/malware scan for uploaded files (if scan service is available)

**Side Effects:**
1. ✅ File is stored in the configured storage backend (local or S3)
2. ✅ `FileMetadata` record is persisted with `status = ACTIVE`
3. ✅ `FileAccessLog` entry (`UPLOAD`) is created for the upload event
4. 📝 **Audit Log** — Entry: `{actorId} uploaded file {fileId} (type: {type}, size: {size})`

---

### 15.2 Delete a File

**Triggered by:** `DELETE /api/v1/files/{fileId}/soft` or `DELETE /api/v1/files/{fileId}/hard`

**Who can perform:** `SA`, `AD` (the spec also allowed the uploader; the endpoints are restricted to `SA`/`AD` in code). Archive / restore (`PUT /files/{fileId}/archive|restore`): `SA`, `AD`, `SM`.

**Side Effects:**
1. ✅ `FileMetadata.status` → `DELETED` (soft delete preferred)
2. ✅ Physical file may be removed from storage or archived
3. ⚠️ **Nullify References** — Check if any entity references this `fileId` and handle gracefully (do not hard-fail on read — return a placeholder)

---

### 15.3 Access File

**Who can perform:** Any authenticated employee via `GET /api/v1/files/{fileId}` (JWT required), subject to RBAC on the parent entity

**Signed URLs:** every `*Url` field in API responses (and `FileMetadataResponse.publicUrl`) is a signed, expiring link of the form `/api/v1/files/public/{fileId}?exp=<epoch seconds>&sig=<HMAC-SHA256>`. It works without a JWT (so it can be used in an `<img>` tag) and stays valid for at least 2 hours (TTL 2 h, 1 h time buckets). `GET /files/public/{fileId}` is public; a missing, invalid or expired signature returns `403 INVALID_FILE_SIGNATURE`.

**Side Effects:**
1. ✅ `FileAccessLog` entry is created with `accessedBy` (`employee:<id>` or `signed-url`), `accessType` (`VIEW` inline, `DOWNLOAD` attachment), timestamp, IP and user agent — written after commit, in its own transaction; a logging failure never breaks the download. Soft delete logs `DELETE`. `GET /api/v1/files/{fileId}/access-log` (`files:admin`) lists them.

---

## 16. RBAC Administration

Roles, the permission catalog and the role → permission matrix are **fixed in code** (`RoleType`, `PermissionCode`, `RolePermissions`); every endpoint is gated by a permission. Roles and permissions cannot be created, edited or deleted, and role↔permission mappings cannot be changed through the API (`GET /rbac/roles`, `GET /rbac/permissions` and `GET /rbac/permissions/matrix` are read-only). What can change at runtime is listed below. Full reference: [rbac/README.md](./rbac/README.md).

**Rules for every change in this section** (`RbacAdministrationGuard`, all **403** unless noted):
- ❌ **BLOCK** — Nobody changes their own roles, custom permissions, data scopes or ACL grants — Error: `SELF_MODIFICATION_FORBIDDEN`
- ❌ **BLOCK** — Only `SA` changes anything of a `SUPER_ADMIN` (roles, grants, scopes, ACLs, and via §8 the account itself) — Error: `SUPER_ADMIN_PROTECTED`
- ✅ **MUST** — The acting employee is the authenticated one; every change is audited at `CRITICAL` level and applies on the target's next request

---

### 16.1 Roles and permissions (read-only)

**Who can perform:** holders of `rbac:read` (`SA`, `AD`)

- ✅ Six system roles; `SUPER_ADMIN` holds every permission
- ✅ The catalog is synchronised into `permissions` / `role_permissions` at application start (`RbacCatalogSyncServiceImpl`); stale rows and custom grants of permissions that left the catalog are removed (logged and audited)
- Removed endpoints: `POST /rbac/roles`, `PUT/DELETE /rbac/roles/{id}`, `POST/DELETE /rbac/roles/{id}/permissions/{permissionId}`, `POST /rbac/permissions`, `PUT/DELETE /rbac/permissions/{id}`

---

### 16.2 Assign / Remove a Role

**Triggered by:** `POST` / `DELETE /api/v1/rbac/employees/{employeeId}/roles/{roleId}` (see also §8.2)

**Who can perform:** holders of `rbac:roles:assign` (`SA`, `AD`)

**Validations:**
- ❌ **BLOCK** — Only `SA` assigns or removes the `SUPER_ADMIN` or `ADMIN` role — Error: `403 PRIVILEGED_ROLE_FORBIDDEN`
- ❌ **BLOCK** — The last `SUPER_ADMIN` keeps the role — Error: `409 LAST_SUPER_ADMIN`
- ❌ **BLOCK** — Already held / not held — Error: `409 ROLE_ALREADY_ASSIGNED` / `ROLE_NOT_ASSIGNED`

---

### 16.3 Custom Employee Permissions

**Triggered by:** `POST /api/v1/rbac/employee-permissions/employees/{employeeId}` with `{"permission": "clients:read", "reason": "…"}` (grant), `DELETE /api/v1/rbac/employee-permissions/employees/{employeeId}/permissions/{code or id}` (revoke), `DELETE /api/v1/rbac/employee-permissions/employees/{employeeId}` (revoke all)

**Who can perform:** Grant / revoke: holders of `rbac:permissions:grant` (`SA` by default). Reads: `rbac:read`.

**Validations:**
- ❌ **BLOCK** — The permission must be in the catalog — Error: `422 UNKNOWN_PERMISSION`
- ❌ **BLOCK** — Only `SA` grants or revokes `rbac:*` permissions — Error: `403 RBAC_PERMISSION_GRANT_FORBIDDEN`
- ❌ **BLOCK** — A non-`SA` granter grants or revokes only permissions they hold — Error: `403 PERMISSION_NOT_HELD`
- ❌ **BLOCK** — Already granted — Error: `409 DUPLICATE_RESOURCE`

**Side Effects:**
1. ✅ The grant is a Spring authority from the employee's next request: it opens every endpoint gated on that permission and appears in `permissions[]` of `/auth/me` and in `allowedActions`
2. 📝 **Audit Log** — `GRANT_PERMISSION` / `REVOKE_PERMISSION` / `REVOKE_ALL_PERMISSIONS`

---

### 16.4 Create a Data Scope

**Triggered by:** `POST /api/v1/rbac/employees/{employeeId}/scopes` (list: `GET /rbac/employees/{employeeId}/scopes`; read / update / delete one scope: `GET|PUT|DELETE /rbac/employees/scopes/{scopeId}`)

**Who can perform:** holders of `rbac:scopes:manage` (`SA`, `AD`); reads `rbac:read`

**Validations:**
- ✅ **MUST** — `LOCATION` value is the id of an existing storage location; `ASSIGNMENT` value is `OWN`; `DEPARTMENT` value is non-blank (trimmed) — Error: `422 INVALID_SCOPE_VALUE`
- ❌ **BLOCK** — Same type and value already present — Error: `409 DUPLICATE_RESOURCE`
- ❌ **BLOCK** — An update may change only `effect` and `description` — Error: `422 SCOPE_TYPE_VALUE_IMMUTABLE`

**Side Effects:**
1. ✅ `EmployeeDataScope` is persisted and takes effect on the employee's next request: `LOCATION`, `ASSIGNMENT` and `DEPARTMENT` scopes filter every module, including statistics, totals and dashboards (see Cross-Cutting Rules and [rbac/README.md §6](./rbac/README.md#6-data-scopes-by-module)). Dashboards are evicted after every scope change
2. 🔔 **Notify Employee** — Their data visibility has been updated — ✅ *implemented* (`DATA_SCOPE_CHANGED`)
3. 📝 **Audit Log** — Entry: `{actorId} applied {scopeType} scope ({effect}) to employee {employeeId}`

---

### 16.5 Grant / Revoke Resource ACL

**Triggered by:** `POST /api/v1/rbac/acl/{resourceType}/{resourceId}` (grant), `DELETE /api/v1/rbac/acl/{aclId}` (revoke one), `DELETE /api/v1/rbac/acl/{resourceType}/{resourceId}` (revoke all — `rbac:acl:purge`, `SA`)

**Who can perform:** holders of `rbac:acl:manage` (`SA`, `AD`)

**Validations:**
- ✅ **MUST** — The record exists — Error: `404 RESOURCE_NOT_FOUND`
- ✅ **MUST** — The recipient employee or role exists — Error: `422 ACL_SUBJECT_NOT_FOUND`
- ❌ **BLOCK** — No grant to yourself or to a role you hold — Error: `403 SELF_MODIFICATION_FORBIDDEN`
- ❌ **BLOCK** — Identical grant exists — Error: `409 DUPLICATE_RESOURCE`

**Side Effects:**
1. ✅ `ResourceACL` entry is created/deleted with `grantedBy` = the authenticated employee. Grants are honoured on `GET /{id}` and `PUT /{id}` of the six ACL resource types (`READ` allows reading, `WRITE` / `ADMIN` allow updating; delete is never ACL-granted)
2. 📝 **Audit Log** — Entry: `{actorId} granted {accessLevel} on {resourceType}/{resourceId} to {subjectType}/{subjectId}`

---

## 17. Notification System

### 17.1 Notification Generation

Notifications are created by business events listed throughout this document. Each notification must include:

| Field | Description |
|-------|-------------|
| `recipientId` | Employee ID who receives the notification |
| `eventType` | Enum: `VEHICLE_ADDED`, `SALE_COMPLETED`, `RESERVATION_CREATED`, `RESERVATION_EXPIRED`, `TASK_ASSIGNED`, `TASK_OVERDUE`, `INQUIRY_ASSIGNED`, `INSPECTION_COMPLETED`, `LOCATION_NEAR_CAPACITY`, etc. |
| `title` | Short notification title |
| `message` | Full message text (may use templates with `{{variable}}` placeholders) |
| `resourceType` | Type of related resource (e.g., `CAR`, `SALE`, `TASK`) |
| `resourceId` | ID of the related resource |

---

### 17.2 Notification Delivery Rules

- ✅ Respect employee **quiet hours** — do not deliver notifications outside configured working hours; queue instead
- ✅ Respect **opt-out preferences** — if an employee has opted out of a notification type, do not send it
- ✅ **Digest Mode** — if employee has digest mode enabled, batch notifications into periodic summaries
- ✅ **Retry** — if delivery fails, retry up to 3 times with exponential backoff — *implemented*: the job becomes `FAILED` (`retries`, `lastError`); `NotificationRepublishScheduler` re-sends it after 1, 2, 4 min (`notification.delivery.backoff-seconds` doubled, max 1 h) and marks it `CANCELLED` after the 4th failed attempt (`notification.delivery.max-attempts=4`)

---

### 17.3 Mark Notification as Read

**Who can perform:** The notification recipient only (and `SA`/`AD` for admin view). Marking someone else's notification as read returns **403 `NOT_NOTIFICATION_RECIPIENT`**; admins are unaffected.

The current user's notifications are addressed through `/api/v1/notifications/me` (paged list), `/me/unread-count`, `/me/stats` and `PUT /me/read-all`; the recipient comes from the JWT. The older `/notifications/recipient/{type}/{id}/**` paths remain for admin tooling but are self-or-admin (403 otherwise).

---

### 17.4 Real-time Delivery (SSE)

1. Client calls `POST /api/v1/notifications/stream-ticket` → `{ ticket, expiresAt }` (single-use, valid 60 s).
2. Client opens `GET /api/v1/notifications/stream/me?ticket=…` with a native `EventSource` (no `Authorization` header needed). Tickets are refused for inactive employees.
3. The stream sends a `connected` event, then a `notification` event per delivered notification, plus a `:heartbeat` comment every 25 s.

Preferences for the current user: `GET` / `PUT /api/v1/notifications/preferences/me`.

---

## Status Transition Rules

These are the rules enforced by the services and advertised to clients through `allowedActions` on the detail endpoints.

### Car / Motorcycle Status Transitions

![Vehicle status state machine](images/vehicle-status-fsm.png)

- **Car statuses:** `AVAILABLE`, `RESERVED`, `SOLD`, `MAINTENANCE`. There is no `UNDER_INSPECTION` or `IN_TRANSIT`.
- **Motorcycle statuses:** `AVAILABLE`, `RESERVED`, `SOLD`, `MAINTENANCE`, `INSPECTION_PENDING`, `ON_HOLD`, `DAMAGED`, `TRANSFER_PENDING`, `EXPORTED`.
- **Manual changes** (`PUT /{cars|motorcycles}/{id}/status`, roles `SA`, `AD`, `SM`): cars only `AVAILABLE` ⇄ `MAINTENANCE`; motorcycles may move between any statuses other than `RESERVED` / `SOLD`. No manual change is offered while the vehicle is `RESERVED`.
- `AVAILABLE` → `RESERVED` only via **reservation creation** (or inquiry conversion). Calendar events, including `TEST_DRIVE`, never change the status.
- `RESERVED` → `AVAILABLE` only on reservation **cancel** or **expiry**.
- → `SOLD` only via **sale creation** (or reservation conversion); setting `SOLD` on the status endpoint → `409 INVALID_STATUS_TRANSITION`.
- `MAINTENANCE` → `RESERVED` is blocked.
- `SOLD` is a **terminal state**: the vehicle is read-only (empty `allowedActions`) and its status cannot change unless the sale is deleted (`SA` only), which reverts it to `AVAILABLE`.

---

### Inquiry Status Transitions

![Inquiry status state machine](images/inquiry-status-fsm.png)

- `OPEN` → `IN_PROGRESS` | `CLOSED`
- `IN_PROGRESS` → `RESPONDED` | `CLOSED`
- `RESPONDED` → `CLOSED`
- `CLOSED` is terminal; anything else → `409 INVALID_STATUS_TRANSITION`.
- `RESPONDED` requires response text.
- Converting to a reservation requires `OPEN` or `IN_PROGRESS` and an `AVAILABLE` vehicle; the inquiry becomes `IN_PROGRESS`.

---

### Reservation Status Transitions

![Reservation status state machine](images/reservation-status-fsm.png)

- Statuses: `PENDING`, `CONFIRMED` (both *active*), `FULFILLED`, `EXPIRED`, `CANCELLED`. New reservations are created directly as `CONFIRMED`.
- `PENDING` / `CONFIRMED` → `CANCELLED` via `POST /reservations/{id}/cancel`; → `EXPIRED` via the expiry scheduler. Both release the vehicle back to `AVAILABLE`.
- Convert to sale requires `CONFIRMED` **and** `depositPaid = true`; the reservation becomes `FULFILLED` and the vehicle becomes `SOLD`.
- A `FULFILLED` reservation cannot be cancelled, deleted or re-statused (409 `RESERVATION_FULFILLED`; delete the sale instead) and is never expired. Cancelling or expiring a reservation returns the vehicle to `AVAILABLE` only while it is still `RESERVED`, so a sold vehicle is never released.
- `EXPIRED` and `CANCELLED` are terminal.

---

### Task Status Transitions

![Task status state machine](images/task-status-fsm.png)

- Statuses: `TODO`, `IN_PROGRESS`, `REVIEW`, `DONE`.
- The **assignee** may move `TODO` → `IN_PROGRESS` → `REVIEW`.
- **Managers** (`SA`, `AD`, `SM`) may move a task to any status (including `REVIEW` → `DONE` and sending `REVIEW` back to `IN_PROGRESS`).
- `DONE` tasks cannot be deleted.
- These rules are enforced by `PUT /tasks/{id}/status` and `PUT /tasks/{id}` (403 `TASK_TRANSITION_NOT_ALLOWED`).

---

## Cross-Cutting Rules

### Authentication & Authorization

- 🔒 Every API call must include a valid JWT Bearer token, except the public endpoints: `POST /auth/login`, `POST /auth/refresh` (the refresh token in the body is the credential), `POST /auth/forgot-password`, `POST /auth/reset-password`, `GET /auth/validate-session`, signed file links (`GET /files/public/{fileId}?exp&sig`) and the SSE stream opened with a one-time ticket (`GET /notifications/stream/me?ticket=…`)
- 🔒 Login failures return a generic `401 AUTHENTICATION_FAILED` for both unknown email and wrong password (no user enumeration); valid credentials on an `INACTIVE` / `SUSPENDED` account return `403 ACCOUNT_INACTIVE`
- 🔒 Access tokens are HS256 JWTs valid for 24 h. A login with `rememberMe: true` (mobile app) also returns a refresh token: valid 30 days, usable once, replaced on every `POST /auth/refresh`. Using an old one again more than 30 s later signs that device out (`401 SESSION_EXPIRED`), because the token may have been stolen
- 🔒 A protected call returns `401` with `AUTHENTICATION_REQUIRED` (no token), `TOKEN_EXPIRED` (expired token) or `INVALID_TOKEN` (malformed / forged / wrong-signature token) (`/auth/me` returns `SESSION_EXPIRED`; `/auth/validate-session` answers 200 with `errorCode: TOKEN_EXPIRED`)
- 🔒 Permission checks (`@PreAuthorize("hasAuthority('<resource>:<action>')")`, permissions from the employee's roles plus custom grants) run before business logic; return `403 ACCESS_DENIED` if the permission is missing
- 🔒 Employees manage their own account via `PUT /auth/me/password` (`409 INVALID_CURRENT_PASSWORD` / `PASSWORD_UNCHANGED`) and `PUT /auth/me/profile` (name, phone, profile image). Email, position, roles and status are admin-only
- 🔒 Every request re-checks the employee: a deactivated account, a password change or "sign out everywhere" (`POST /auth/logout-all`) ends all access and refresh tokens at once, and push notifications to those phones stop
- 🔒 **Purchase price is for administrators.** `purchasePrice` (cars, motorcycles, dashboards) and what reveals it (`profitMargin`; a vehicle's `profit` and `margin` on the finance dashboard) are returned only to holders of `inventory:value` (`SA`, `AD`), and only they may sort by it (`403 PURCHASE_PRICE_RESTRICTED`). `SM` can enter it when adding a vehicle. Ledger rows of type `PURCHASE` still show their amount to `FI`
- 🔒 **Data scopes are enforced** (`DataScopeFilter`, `ScopeSpecifications`). `SUPER_ADMIN` and internal calls without an authenticated employee (schedulers) are never restricted. Semantics: no `INCLUDE` values for a scope type means unrestricted for that type, otherwise limited to the `INCLUDE` values; `EXCLUDE` values are always removed. Unparseable `LOCATION` values fail closed (restrict to nothing)
  - Scopes apply in **every module**, and all restrictions that apply to a module are combined with AND. The full module table is in [rbac/README.md §6](./rbac/README.md#6-data-scopes-by-module)
  - **`LOCATION` scope** follows the vehicle's storage location: cars and motorcycles (incl. inventory statistics, motorcycle counts / value / average price), storage locations themselves (list, available, detail, capacity, vehicles at location), car and motorcycle inspections, inquiries, sales, reservations, financial transactions and events. Records with no vehicle (an inquiry, ledger row or event without a vehicle) are not location-bound. A vehicle with no location is hidden if any `INCLUDE` exists but visible under `EXCLUDE`-only scopes. Write guards deny update, delete, status change, move (source **and** target location) and create (target location) outside scope
  - **`ASSIGNMENT` scope** (any `INCLUDE` entry, conventionally `OWN`) limits owned records to the employee's own: inquiries (assigned employee), tasks (assignee), sales (selling employee), events (attendee). Clients are limited to "my clients" — a client with an inquiry assigned to me or a sale by me, plus new clients with no inquiry and no sale yet — and reservations to those of my clients
  - **`DEPARTMENT` scope** (department names, case-insensitive) limits the same owned records to owners in the listed departments, clients and reservations to my departments' clients, and the employee directory to those departments (an employee always sees themselves). `EXCLUDE` wins; an owner without a department passes only when there are no `INCLUDE` entries
  - Statistics, totals (revenue, commission, ledger totals, financial summary) and all dashboards are computed from the scoped data
  - Denials return **`403 DATA_SCOPE_DENIED`** ("This record is outside your data scope") via `ForbiddenException` for by-id reads / updates / deletes and for creating a sale, reservation, inspection or ledger row on a vehicle outside the scope. An ACL `READ` grant on the record overrides it for cars, clients, inquiries, reservations, sales and transactions
  - Uniqueness checks (VIN, registration) are deliberately not scoped
- 🔒 **Resource ACLs are enforced for the six `ResourceType`s** (cars, clients, inquiries, reservations, sales, transactions): Levels are ordered `READ < WRITE < ADMIN` and a higher grant satisfies lower ones. Controllers OR an ACL grant onto the permission check for `GET /{id}` (inquiries, reservations, sales, transactions; cars and clients are already open) and `PUT /{id}` (all six) via `@recordAccess`; delete is never ACL-granted. A `READ` grant on a specific record of these types also lets the employee see it outside their data scope. Motorcycle and task records are not ACL resource types
- 🔒 Custom per-employee grants of catalog permissions are Spring authorities, so they open exactly the endpoints gated on that permission
- 🔒 `SUPER_ADMIN` holds every permission and bypasses all scope checks
- 🔒 RBAC changes follow §16: no self-modification, `SUPER_ADMIN`/`ADMIN` roles and anything of a `SUPER_ADMIN` only by `SA`, last `SUPER_ADMIN` protected

---

### Audit Logging

- 📝 Every **create**, **update**, **delete**, and **status change** must produce an audit log entry
- 📝 Audit entries must capture: `actorId`, `actionType`, `entityType`, `entityId`, `timestamp`, `changedFields` (for updates)
- 📝 Audit logs are **immutable** — they must not be editable or deletable through any API endpoint

---

### Transactional Integrity

- ✅ All side effects listed under a business event (status updates, count changes, financial transactions, movement records) **must execute within the same database transaction**
- ✅ If any side effect fails, the entire operation must be rolled back
- ✅ Notifications are dispatched **after** the transaction commits (to avoid notifying on rollbacks)

---

### Cache Invalidation

Caches must be invalidated on any write that affects the cached data. *In the current code `@Cacheable` is applied only to the dashboard endpoints (`DashboardServiceImpl`, including `/dashboard/me`). Dashboards are cached per employee (they are data-scoped). `DashboardCacheEvictionAspect` clears all five dashboard caches after any successful write-style service method (create*, update*, delete*, move*, assign*, cancel*, convert*, expire*, mark*, increment*, add*, remove*), including every write in `service.impl.rbac` (scope, role, permission and ACL changes), once the transaction commits; the 5-minute TTL is only the fallback. The other keys below describe the intended scheme and are not wired.*

| Cache Key Pattern | Invalidated When |
|-------------------|-----------------|
| `cars:list:*` | Car created, updated, deleted, status changed |
| `cars:detail:{id}` | Car updated, status changed, moved |
| `motorcycles:list:*` | Motorcycle created, updated, deleted |
| `location:{id}:count` | Vehicle added/moved/sold at that location |
| `dashboard:*` | Any write-style service call, including data-scope, role, permission and ACL changes (evicted by `DashboardCacheEvictionAspect`; implemented) |
| `employee:{id}:permissions` | Role or permission change |

---

### Dates and Time Zones

- ✅ All timestamps are stored and processed in UTC (JVM default time zone and `hibernate.jdbc.time_zone` pinned to UTC)
- ✅ API responses serialize date-times as ISO-8601 with `Z` (`2026-12-04T10:15:30Z`); inputs may use `Z`, any offset (converted to UTC) or no offset (treated as UTC)
- `LocalDate` fields stay `yyyy-MM-dd`

---

### Pagination and Sorting

- ✅ All lists use `page` (0-based), `size` (default 20, capped at 100) and repeatable `sort=field,asc|desc`; an unknown sort field returns `400 INVALID_SORT_FIELD`
- ✅ Lists return `PageResponse { content, pageNumber, pageSize, totalElements, totalPages, first, last }`

---

### Duplicate Prevention

- ✅ VIN numbers are globally unique across all cars (enforced at DB level)
- ✅ VIN numbers are globally unique across all motorcycles (enforced at DB level)
- ✅ Registration numbers are unique per vehicle type
- ✅ Employee email is globally unique
- ✅ Client email is globally unique
- ✅ Only one active (`PENDING` / `CONFIRMED`) reservation per vehicle at any time (enforced by `ReservationServiceImpl`; `reservations.car_id` is no longer unique since V27, so a vehicle can have many reservations over time)
- ✅ Only one sale per vehicle (unique constraint on `car_id` in `sales`)
- ✅ Storage location name is globally unique

---

### Soft-Delete Guidelines

The following entities should prefer soft-delete (status change) over hard-delete:

| Entity | Preferred Approach |
|--------|-------------------|
| Clients | Set `status = INACTIVE` |
| Employees | Set `status = INACTIVE` |
| Files | Set `status = DELETED` |
| Vehicles | **Hard delete only** if no linked records |

---

*This document should be reviewed and updated whenever new features are added or existing business rules are modified.*

**Document Owner:** WheelShift Pro Development Team  
**Version:** 1.1  
**Last Updated:** December 5, 2026
