# Data Contract

What each record contains, what a form may send, and how to display it. Field names are the exact JSON names the API returns, so a prototype built on them can be wired up later without renaming anything.

Start with the [design brief](README.md). Layouts are in [SCREENS.md](SCREENS.md). Mock records in these shapes are in [sample-data.json](sample-data.json).

## How to read the tables

| Mark in **Form** | Meaning |
|---|---|
| ● | Required when creating |
| ○ | Optional input |
| – | Read-only: returned by the API, never typed by the user |

`#` after a number is a maximum length (`text #128` = up to 128 characters). `long text` has no limit. Fields without a value are left out of the response, so every ○ field needs an empty state.

**Contents:** [Entity map](#1-entity-map) · [Shared formats](#2-shared-formats) · [Vehicles](#3-vehicles) · [Inspections and movements](#4-inspections-and-movements) · [Locations](#5-storage-locations) · [People](#6-people) · [Sales pipeline](#7-sales-pipeline) · [Finance](#8-financial-transactions) · [Tasks and events](#9-tasks-and-calendar-events) · [Notifications](#10-notifications) · [Dashboards](#11-dashboards) · [Administration](#12-administration) · [Files](#13-files) · [Enums](#14-enums)

---

## 1. Entity map

```mermaid
erDiagram
    CAR_MODEL ||--o{ CAR : "is a"
    MOTORCYCLE_MODEL ||--o{ MOTORCYCLE : "is a"
    STORAGE_LOCATION ||--o{ CAR : stores
    STORAGE_LOCATION ||--o{ MOTORCYCLE : stores
    CAR ||--o{ INSPECTION : has
    MOTORCYCLE ||--o{ INSPECTION : has
    CAR ||--o{ MOVEMENT : has
    MOTORCYCLE ||--o{ MOVEMENT : has
    CLIENT ||--o{ INQUIRY : asks
    CLIENT ||--o{ RESERVATION : holds
    CLIENT ||--o{ SALE : buys
    EMPLOYEE ||--o{ INQUIRY : "is assigned"
    EMPLOYEE ||--o{ SALE : sells
    EMPLOYEE ||--o{ TASK : "is assigned"
    EMPLOYEE }o--o{ EVENT : attends
    EMPLOYEE }o--o{ ROLE : has
    SALE ||--|| TRANSACTION : "creates ledger row"
    INQUIRY }o--|| CAR : "about (or motorcycle)"
    RESERVATION }o--|| CAR : "holds (or motorcycle)"
    SALE |o--|| CAR : "of (or motorcycle)"
    TRANSACTION }o--o| CAR : "for (or motorcycle)"
    EVENT }o--o| CAR : "about (or motorcycle)"
```

Three relationships shape the UI:

- **Car or motorcycle, never both.** Inquiries, reservations and sales point to exactly one vehicle, through `carId` or `motorcycleId`. Transactions and events may have one or none. One vehicle picker with a Car / Motorcycle switch serves all of them.
- **A vehicle has many reservations over time but only one active one** (`PENDING` or `CONFIRMED`), and at most one sale.
- **An inquiry and the reservation made from it are not linked by an id.** They only share a client and a vehicle, so do not design a "from lead #12" link.

---

## 2. Shared formats

| Kind | On the wire | Show as |
|---|---|---|
| Money | Number, `519000.00`, no currency code | `₹5,19,000` (Indian grouping). Rupees are an assumption from the seed data; the API does not name a currency |
| Date | `2026-12-04` | `4 Dec 2026` |
| Date and time | `2026-12-04T10:15:30Z`, always UTC | User's local time; relative in feeds ("2 h ago") |
| Percent | `5.0` means 5 % | `5%` |
| Enum | `IN_PROGRESS` | `In progress`; labels come from `GET /meta/enums` |
| Image or file | Upload first, submit the `…Id`, display the `…Url` | URLs expire after about 2 hours and work directly in `<img>` |

Every list is paged: `content`, `pageNumber` (from 0), `pageSize` (default 20, max 100), `totalElements`, `totalPages`, `first`, `last`.

### Vehicle summary

Inquiries, reservations, sales, transactions and events return a `vehicle` object with everything a card needs. It is missing when a transaction or event has no vehicle.

`type` (`CAR` or `MOTORCYCLE`), `id`, `vinNumber`, `registrationNumber`, `make`, `model`, `variant`, `year`, `color`, `sellingPrice`, `status`, `primaryImageUrl`

Every record also has `id`, `createdAt` and usually `updatedAt`; the tables leave them out.

---

## 3. Vehicles

### 3.1 Car

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `carModelId` | id | ● | Pick make → model → variant |
| `carModelMake`, `carModelModel`, `carModelVariant` | text | – | Title: `{year} {make} {model} {variant}` |
| `fuelType`, `transmissionType`, `bodyType` | enum, enum, text | – | From the model |
| `vinNumber` | text | ● | Exactly 17 characters, unique |
| `registrationNumber` | text #32 | ○ | Unique; number-plate style |
| `year` | integer | ● | 1980–2100 |
| `color` | text #32 | ○ | |
| `mileageKm` | integer | ○ | ≥ 0; `28,800 km` |
| `engineCc` | integer | ○ | ≥ 0 |
| `status` | CarStatus | ○ | New cars: `AVAILABLE` (default) or `MAINTENANCE` only |
| `storageLocationId` | id | ○ | Offer only locations with free space |
| `storageLocationName` | text | – | |
| `purchaseDate` | date | ○ | Drives "days in stock" |
| `purchasePrice` | money | ○ | ≥ 0. **Admins only**: missing for everyone else, who also cannot sort by it |
| `sellingPrice` | money | ○ | ≥ 0. Listed price; missing → "Price not set" |
| `doors`, `seats` | integer | ○ | |
| `cargoCapacityLiters` | integer | ○ | |
| `acceleration0To100` | decimal | ○ | Seconds |
| `topSpeedKmh` | integer | ○ | |
| `features` | key/value map | ○ | `{"Sunroof": "Panoramic"}`; repeater input |
| `primaryImageId` / `primaryImageUrl` | file | ○ | Cover photo |
| `galleryImageIds` / `galleryImageUrls` | files | ○ | |
| `documentFileIds` / `documentFileUrls` | files | ○ | RC, insurance |
| `allowedActions` | list | – | Detail only: which buttons to show |

**Filters (combine freely):** VIN, status, location, brand, model, year range, selling price range.

**Statistics:** `totalCars`, `availableCars`, `reservedCars`, `soldCars`, `maintenanceCars`, `byStatus`. Inventory value (`GET /cars/inventory-value`, admins only) is the **purchase** cost of available and reserved cars. The admin dashboard's `totalValue` is the **listed selling** price of available vehicles. Label them "Stock cost" and "Listed value" so they do not look like a mistake.

### 3.2 Motorcycle

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `motorcycleModelId` | id | ● | |
| `make`, `model`, `variant`, `modelYear`, `motorcycleModelFullName` | text | – | |
| `vinNumber` | text | ● | Exactly 17 characters, unique |
| `registrationNumber` | text #20 | ○ | Unique |
| `engineNumber`, `chassisNumber` | text #50 | ○ | |
| `manufactureYear` | integer | ● | ≥ 1900 |
| `registrationDate` | date | ○ | |
| `color` | text #50 | ○ | |
| `mileageKm` | integer | ○ | ≥ 0 |
| `status` | MotorcycleStatus | ○ | Any except `RESERVED` and `SOLD` |
| `storageLocationId` / `storageLocationName` | id / text | ○ | |
| `purchasePrice` | money | ● | > 0. **Admins only** when reading. On an edit, leave it out to keep the saved value |
| `purchaseDate` | date | ● | |
| `sellingPrice` | money | ○ | > 0 |
| `minimumPrice` | money | ○ | > 0. Lowest acceptable price. Not enforced by the server, so warn in the sale form |
| `previousOwners` | integer | ○ | "2nd owner" |
| `insuranceExpiryDate`, `pollutionCertificateExpiry` | date | ○ | |
| `isInsuranceExpired`, `isPollutionCertificateExpired` | yes/no | – | Red warning chips |
| `isFinanced`, `isAccidental` | yes/no | ○ | Warning chips when yes |
| `description` | long text | ○ | |
| `primaryImageId` / `primaryImageUrl` | file | ○ | |
| `galleryImageIds` / `galleryImageUrls` | files | ○ | |
| `documentFileIds` / `documentFileUrls` | files | ○ | |
| `profitMargin` | money | – | Selling minus purchase price, an **amount**, not a percent. **Admins only** |
| `powerToWeightRatio` | decimal | – | |
| `ageInYears` | integer | – | |
| `fullIdentification` | text | – | "Honda Activa 6G - KA01AB1234" |
| `allowedActions` | list | – | Detail only |

Specification fields, all optional; group them in the form and on the detail page:

| Group | Fields |
|---|---|
| Engine | `engineType`, `maxPowerBhp`, `maxTorqueNm`, `coolingSystem` (enum), `fuelTankCapacity` (litres), `claimedMileageKmpl` |
| Dimensions | `lengthMm`, `widthMm`, `heightMm`, `wheelbaseMm`, `groundClearanceMm`, `kerbWeightKg` |
| Brakes, suspension, tyres | `frontBrakeType`, `rearBrakeType`, `absAvailable`, `frontSuspension`, `rearSuspension`, `frontTyreSize`, `rearTyreSize` |
| Features | `hasElectricStart`, `hasKickStart`, `hasDigitalConsole`, `hasUsbCharging`, `hasLedLights`, `additionalFeatures` (text) |

**Filters (combine freely):** the same as for cars, plus one text search over VIN, registration, make and model.

### 3.3 Vehicle models (catalogue)

| Field | Type | Car form | Motorcycle form | Notes |
|---|---|:--:|:--:|---|
| `make`, `model` | text #64 (car), #100 (motorcycle) | ● | ● | Make + model + variant is unique |
| `variant` | text | ● | ○ | |
| `fuelType` | FuelType | ○ | ● | |
| `transmissionType` | TransmissionType | ○ | ● | |
| `exShowroomPrice` | money | ○ | ○ | New price; useful beside the selling price |
| `modelImageId` / `modelImageUrl` | file | ○ | ○ | Fallback when a vehicle has no photo |
| `bodyType` | text #32 | ○ | | "Hatchback", "SUV" |
| `emissionNorm` | text #32 | ○ | | "BS VI" |
| `gears` | integer | ○ | | |
| `year` | integer | | ● | ≥ 1900 |
| `engineCapacity` | integer | | ○ | cc |
| `vehicleType` | MotorcycleVehicleType | | ● | Scooter, Cruiser … |
| `isActive` | yes/no | | ○ | |
| `fullName` | text | | – | |

### 3.4 Similar vehicles (AI)

Up to 5 suggestions by default (20 at most), each with `id`, `make`, `model`, `variant`, `year`, `color`, `mileageKm`, `sellingPrice`, `status`, `storageLocationName`, `primaryImageUrl`, `score` and `reason`. `score` runs from 0 to 1: show `0.87` as "87% match". When `similaritiesAvailable` is false, hide the panel.

---

## 4. Inspections and movements

Car and motorcycle inspections are separate records with different fields. The design needs two form variants.

### 4.1 Car inspection

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `carId` / `carVin` | id / text | ● | |
| `inspectionDate` | date | ● | Not in the future |
| `inspectorId`, `inspectorName` | id / text | ○ | `inspectorId` is set by the server; the form may send `inspectorName` |
| `exteriorCondition`, `interiorCondition`, `mechanicalCondition`, `electricalCondition` | long text | ○ | Free-text notes |
| `accidentHistory`, `requiredRepairs` | long text | ○ | |
| `estimatedRepairCost` | money | ○ | ≥ 0 |
| `inspectionPass` | yes/no | ○ | Can be missing: show Pass / Fail / No result |
| `inspectionImageIds` / `inspectionImageUrls` | files | ○ | |
| `inspectionReportFileId` / `inspectionReportFileUrl` | file | ○ | PDF report |
| `reportUrl` | link #512 | ○ | External report |

### 4.2 Motorcycle inspection

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `motorcycleId` / `motorcycleVin` | id / text | ● | |
| `inspectionDate` | date | ● | Not in the future |
| `inspectorId` / `inspectorName` | id / text | ○ | Employee picker |
| `overallCondition` | text #20 | ● | Use `EXCELLENT`, `GOOD`, `FAIR`, `POOR` |
| `engineCondition`, `transmissionCondition`, `suspensionCondition`, `brakeCondition`, `tyreCondition`, `electricalCondition`, `bodyCondition` | text #20 | ○ | Same four values: a tap-to-rate checklist |
| `hasAccidentHistory`, `requiresRepair` | yes/no | ○ | |
| `estimatedRepairCost` | money | ○ | ≥ 0 |
| `repairNotes`, `notes` | long text | ○ | |
| `passed` | yes/no | ○ | |
| `inspectionImageIds` / `inspectionImageUrls` | files | ○ | |
| `inspectionReportFileId` / `inspectionReportFileUrl` | file | ○ | |

A failed inspection notifies the store managers. It does **not** change the vehicle's status, so offer "Move to maintenance" as a follow-up to users who can edit the vehicle.

### 4.3 Vehicle movement (read-only timeline)

`vehicleType`, `vehicleId`, `fromLocationId`, `fromLocationName`, `toLocationId`, `toLocationName`, `movedAt`, `movedById`, `movedByName`, `notes`. A row is written each time a vehicle is moved. `fromLocationName` may be missing.

---

## 5. Storage locations

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `name` | text #128 | ● | Unique |
| `address` | text #256 | ● | |
| `contactPerson` | text #64 | ○ | |
| `contactNumber` | text #32 | ○ | |
| `totalCapacity` | integer | ● | ≥ 1, never below the current count |
| `currentCarCount`, `currentMotorcycleCount`, `currentVehicleCount` | integer | – | |
| `availableCapacity` | integer | – | Free slots |
| `locationImageId` / `locationImageUrl` | file | ○ | |

Capacity bar: normal below 80 %, amber from 80 %, red at 100 %. These are the levels that trigger notifications.

---

## 6. People

### 6.1 Client

Clients are records, not users: they have no login.

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `name` | text #128 | ● | |
| `email` | email #128 | ● | Unique |
| `phone` | text #32 | ○ | Tap to call on mobile |
| `location` | text #128 | ○ | City |
| `status` | ClientStatus | ○ | `ACTIVE` or `INACTIVE`. Inactive clients cannot get new inquiries |
| `totalPurchases` | integer | – | |
| `lastPurchase` | date | – | |
| `profileImageId` / `profileImageUrl` | file | ○ | |
| `documentFileIds` / `documentFileUrls` | files | ○ | ID and address proof |

**Statistics:** `totalClients`, `activeClients`, `inactiveClients`.

### 6.2 Employee

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `name` | text #128 | ● | |
| `email` | email #128 | ● | Unique; used to sign in |
| `password` | text 8–128 | ○ | Never returned. Leave empty to email an invitation link (valid 72 h) |
| `phone` | text #32 | ○ | |
| `position`, `department` | text #64 | ○ | |
| `joinDate` | date | ○ | |
| `status` | EmployeeStatus | ○ | |
| `profileImageId` / `profileImageUrl` | file | ○ | |
| `roles` | list of RoleType | – | Assigned separately, on the employee page |
| `lastLogin` | date-time | – | Missing → "Never signed in" |

The picker endpoint (`GET /employees/lookup`) returns a short form: `id`, `name`, `position`, `status`, `roles`.

**Performance:** `employeeId`, `employeeName`, `position`, `startDate`, `endDate`, `totalSales`, `totalRevenue`, `totalCommission`, `averageSalePrice`.

### 6.3 Signed-in session

`employeeId`, `name`, `email`, `position`, `status`, `roles`, `permissions`, `dataScopes`, `tokenExpiresAt`; plus `accessToken` and `tokenType` at sign-in. Decide which menus and buttons to show from `permissions`, not from the role name.

The mobile app signs in with `rememberMe: true` and also gets `refreshToken` and `refreshTokenExpiresAt` (30 days, renewed on every use). It uses them to stay signed in when the 24-hour access token ends.

---

## 7. Sales pipeline

Every record in this section includes the `vehicle` summary ([§2](#vehicle-summary)), so a card can say "2021 Hyundai Santro" with its photo and price.

### 7.1 Inquiry (lead)

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `carId` / `carVin` or `motorcycleId` / `motorcycleVin` | id / text | ● | Exactly one vehicle |
| `clientId` / `clientName` / `clientEmail` | id / text | ● | Client must be `ACTIVE` |
| `assignedEmployeeId` / `assignedEmployeeName` | id / text | ○ | Missing → "Unassigned" |
| `inquiryType` | text #64 | ○ | Free text; use the list below |
| `message` | long text | ○ | What the client asked |
| `status` | InquiryStatus | – | New inquiries always start `OPEN` |
| `response` | long text | ○ | Needed before `RESPONDED` |
| `responseDate` | date-time | – | When the response was last written |
| `followUpDate` | date | ○ | Next planned contact; late when it has passed and the lead is not closed |
| `attachmentFileIds` / `attachmentFileUrls` | files | ○ | |
| `allowedActions` | list | – | Detail only |

`inquiryType` values the AI scoring understands: `TEST_DRIVE`, `PURCHASE`, `PRICE_NEGOTIATION`, `FINANCING`, `VISIT`, `VEHICLE_INFO`, `GENERAL`. Existing records may also hold `TEST_DRIVE_REQUEST`, `PURCHASE_INQUIRY`, `FINANCING_INQUIRY` and `GENERAL_INFO`.

**Filters (combine freely):** client, status, assignee, follow-up due by a date (open and in-progress leads, late ones included), created date range. There is no filter for one vehicle.

**Statistics:** `totalInquiries`, `statusCounts`.

### 7.2 AI lead score

`inquiryId`, `clientId`, `clientName`, `clientEmail`, `inquiryType`, `inquiryStatus`, `assignedEmployeeName`, `score` (0–100), `priority`, `breakdown`, `cached`, `scoredAt`, `aiAvailable`.

`priority` is `Hot` (70 and above), `Warm` (40–69) or `Cold` (below 40).

| `breakdown` key | Label | Max |
|---|---|:--:|
| `purchasing_history` | Purchase history | 30 |
| `inquiry_type` | Type of request | 20 |
| `reservation_status` | Reservation record | 15 |
| `inquiry_frequency` | Recent activity | 15 |
| `response_engagement` | Response engagement | 10 |
| `vehicle_price_band` | Vehicle price band | 10 |

A list is scored in batches of up to 50: `results`, `totalScored`, `failedIds`, `aiAvailable`. When `aiAvailable` is false, hide the score instead of showing 0.

### 7.3 Reservation

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `carId` / `carVin` or `motorcycleId` / `motorcycleVin` | id / text | ● | Vehicle must be `AVAILABLE` |
| `clientId` / `clientName` / `clientEmail` | id / text | ● | |
| `reservationDate` | date-time | ● | |
| `expiryDate` | date-time | ● | In the future, after the reservation date. Countdown |
| `status` | ReservationStatus | – | New reservations start `CONFIRMED` |
| `depositAmount` | money | ○ | ≥ 0; must be > 0 when converting an inquiry |
| `depositPaid` | yes/no | ○ | Later changes use "Mark deposit paid" |
| `notes` | long text | ○ | |
| `reservationDocumentIds` / `reservationDocumentUrls` | files | ○ | |
| `allowedActions` | list | – | Detail only |

**Lists:** all, by status, by client, active, expiring in N days (default 7).

**Convert to sale:** `employeeId` (the seller), and optionally `salePrice` (default: the listed price), `commissionRate` (default 5) and `paymentMethod`.

### 7.4 Sale

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `carId` / `carVin` or `motorcycleId` / `motorcycleVin` | id / text | ● | Any vehicle not already sold; locked afterwards |
| `clientId` / `clientName` / `clientEmail` | id / text | ● | |
| `employeeId` / `employeeName` | id / text | ● | Active seller |
| `saleDate` | date-time | ● | Not in the future |
| `salePrice` | money | ● | > 0 |
| `commissionRate` | percent | ○ | Empty → no commission recorded |
| `totalCommission` | money | – | `salePrice × commissionRate ÷ 100` |
| `paymentMethod` | PaymentMethod | ○ | |
| `saleDocumentIds` / `saleDocumentUrls` | files | ○ | Invoice, agreement |
| `documentsUrl` | link #512 | ○ | |

**Lists:** all, date range, by client, by employee. **Totals:** revenue and commission, with an optional date range.

---

## 8. Financial transactions

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `transactionType` | TransactionType | ● | Leave `SALE` out of the form; sales create those rows |
| `amount` | money | ● | > 0, always positive. Direction comes from the type |
| `transactionDate` | date-time | ● | Not in the future |
| `carId` / `carVin` or `motorcycleId` / `motorcycleVin` | id / text | ○ | Empty for overheads such as rent and salaries (type `FEE`). With a vehicle, `vehicle` holds its summary |
| `paymentMethod` | PaymentMethod | ○ | |
| `vendorName` | text #128 | ○ | |
| `description` | long text | ○ | |
| `receiptUrl` | link #512 | ○ | |
| `transactionFileIds` / `transactionFileUrls` | files | ○ | Receipts |
| `saleId` | id | – | Set on `SALE` rows: link to the sale |

Suggested sign and colour: money in (`SALE`, `DEPOSIT`, `FEE`) green `+`; money out (`PURCHASE`, `REPAIR`, `REFUND`) neutral or red `−`. The API does not define a direction. Its own "expenses" figure counts only `PURCHASE` and `REPAIR`.

**Filters (combine freely):** type, payment method, date range, sale.

**Summary:** `startDate`, `endDate`, `totalsByType`, `salesByPaymentMethod`, `transactionCount`.

---

## 9. Tasks and calendar events

### 9.1 Task

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `title` | text #128 | ● | |
| `description` | long text | ○ | |
| `status` | TaskStatus | – | New tasks start `TODO` |
| `priority` | TaskPriority | ○ | Default `MEDIUM` |
| `assigneeId` / `assigneeName` | id / text | ○ | Active employee; missing → "Unassigned" |
| `createdById` / `createdByName` | id / text | – | |
| `dueDate` | date-time | ○ | In the future when set; past and not done → overdue |
| `tags` | text list | ○ | |
| `attachmentFileIds` / `attachmentFileUrls` | files | ○ | |
| `allowedActions` | list | – | Detail only |

**Board:** `columns` (four status lists), `totals` (full count per column), `columnLimit` (100), `doneLimit` (20). Show "+N more" from `totals`.

**Filters:** text, assignee, status, priority, due-date range. **Statistics:** `totalTasks`, `overdueTasks`, `statusCounts`, `priorityCounts`.

There are no comments, subtasks or task-to-vehicle links.

### 9.2 Event

| Field | Type | Form | Notes |
|---|---|:--:|---|
| `type` | text #64 | ● | Free text; suggest `TEST_DRIVE`, `VIEWING`, `DELIVERY`, `INSPECTION`, `MEETING`, `OTHER` |
| `title` | text #128 | ○ | |
| `name` | text #128 | ○ | Legacy duplicate of the title; leave it out of the form |
| `startTime` | date-time | ● | |
| `endTime` | date-time | ○ | After the start |
| `carId` / `carVin` or `motorcycleId` / `motorcycleVin` | id / text | ○ | With a vehicle, `vehicle` holds its summary |
| `clientId` / `clientName` | id / text | ○ | |
| `attendeeIds` / `attendees` | employees | ○ | Up to 50; returned as `{id, name}` |
| `location` | text #255 | ○ | |
| `notes` | text #2000 | ○ | |
| `attachmentFileIds` / `attachmentFileUrls` | files | ○ | |

Reminders go to attendees 24 hours and 1 hour before the start. There are no recurring or all-day events. No type changes the vehicle's status. `INSPECTION` events fill the "scheduled" figures of the inspectors who attend.

---

## 10. Notifications

**Inbox item:** `id`, `title`, `message`, `eventType`, `entityType`, `entityId`, `severity`, `read`, `readAt`, `createdAt`. Tapping an item opens the record named by `entityType` and `entityId`. Choose the icon from `eventType` and the colour from `severity`. Other fields are delivery details: `eventId`, `recipientType`, `recipientId`, `channel`, `status`, `scheduledFor`, `sentAt`, `retries`, `lastError`, `dedupKey`.

Notifications the backend sends today:

| `eventType` | Who gets it | Example text |
|---|---|---|
| `INQUIRY_ASSIGNED` | New assignee | "A new inquiry (#12) has been assigned to you by …" |
| `RESERVATION_CREATED` | Store managers | "Reservation #8 created for … by …" |
| `RESERVATION_EXPIRING` | Store managers | "Reservation #8 for … expires in 20 hours" |
| `RESERVATION_CANCELLED`, `RESERVATION_EXPIRED` | Store managers | "… expired; the vehicle is available again" |
| `SALE_COMPLETED` | Finance and the seller | "Sale #5 recorded for … Amount: …" |
| `INSPECTION_FAILED` | Store managers | "CAR #3 failed inspection #9" |
| `TASK_ASSIGNED`, `TASK_IN_REVIEW`, `TASK_COMPLETED` | People on the task | "Task "…" has been assigned to you" |
| `TASK_OVERDUE` | Assignee and managers | "Task "…" is now overdue" |
| `LOCATION_NEAR_CAPACITY` | Store managers, admins | Location at 80 % or full |
| `EVENT_REMINDER` | Attendees; managers if none | 24 h and 1 h before |
| `DATA_SCOPE_CHANGED` | The employee | Their data access changed |
| `NOTIFICATION_DIGEST` | Anyone using digests | Summary |

Other `eventType` values exist but nothing sends them yet, so leave them out of the preferences screen.

**Preference (one per event type and channel):** `eventType`, `channel` (`IN_APP`, `EMAIL`, `PUSH`), `enabled`, `frequency` (`IMMEDIATE`, `DIGEST`), `quietHoursStart`, `quietHoursEnd`, `timeZone`, `severityThreshold`. `eventType` = `ALL` sets a default for every event. Without a preference, in-app and push are on and email is off.

**Push notification (mobile app):** title, text, and the data `notificationId`, `eventType`, `entityType`, `entityId`, `severity` to open the right screen and mark the item read. **Registering a phone:** the app sends its Firebase `token`, `platform` and `deviceName`. **Registered phone:** `id`, `platform` (`ANDROID`, `IOS`), `deviceName`, `registeredAt`.

---

## 11. Dashboards

`GET /dashboard/me` returns `dashboardType`, `role` and `data` for the signed-in employee. **Never filled** lists fields without a value, because nothing records that data. Leave those widgets out of the design.

Every dashboard also has `notifications`: `unreadCount` and `recent[]`, the 5 most recent items (`id`, `type`, `subject`, `body`, `entityType`, `entityId`, `severity`, `createdAt`, `isRead`).

### Admin

| Block | Fields | Suggested widget |
|---|---|---|
| `overview` | `totalCars`, `availableCars`, `reservedCars`, `totalMotorcycles`, `availableMotorcycles`, `reservedMotorcycles`, `totalVehicles`, `availableVehicles`, `reservedVehicles`, `soldCarsThisMonth` (all sales, both types), `activeInquiries`, `activeReservations`, `totalEmployees`, `activeEmployees` | KPI cards |
| `revenue` | `totalRevenue`, `monthlyRevenue`, `ytdRevenue`, `averageSalePrice`; `revenueTrend[]`: `month`, `monthName`, `revenue`, `salesCount` | KPIs and a Jan–Dec bar chart for the current year |
| `inventory` | `byStatus`, `motorcyclesByStatus`, `byType`, `totalValue`, `avgAge` (days); `agingInventory[]`: `vehicleType`, `vehicleId`, `carId`, `vinNumber`, `make`, `model`, `year`, `daysInInventory`, `purchasePrice` (admins only) | Status bars; table of up to 10 vehicles over 60 days old |
| `topEmployees[]` | `employeeId`, `employeeName`, `position`, `salesCount`, `totalRevenue`, `totalCommission` | Top 5 sellers this month |
| `recentActivities[]` | `id`, `type`, `description`, `amount`, `entityType`, `entityId`, `timestamp`, `performedBy` | Up to 5 recent **sales**, not a general activity feed. Format `amount` yourself |
| `alerts` | `expiringReservations` (next 3 days), `inspectionsDue` (vehicles in stock with no inspection in 365 days), `locationCapacityWarnings` (above 90 %); `details[]`: `type`, `severity`, `message`, `entityType` | Alert strip |

Never filled: `entityId` and `actionUrl` in `alerts.details[]`.

### Sales

| Block | Fields | Suggested widget |
|---|---|---|
| `personalStats` | `activeInquiries`, `convertedInquiries`, `activeReservations`, `salesThisMonth`, `commissionEarned` (this month), `conversionRate` | KPI cards. The "converted" figures count leads marked **responded**, not sales, so label them "Responded" and "Response rate" |
| `pipeline` | `inquiriesByStatus`, `followUpToday`, `followUpThisWeek` (up to Sunday; both include late ones) | Funnel of my leads; "Call today" list |
| `performance` | `monthlySales`, `monthlyTarget`, `targetProgress` (%), `avgSaleValue`; `salesTrend[]`: `month`, `monthName`, `salesCount`, `revenue` | Target ring, bar chart. The target is a server setting and may be missing: design a "no target" state |
| `quickActions` | `pendingResponses` (my open leads), `followUpsDue` (same as `followUpToday`), `expiringReservations` (next 3 days) | Counters that open filtered lists |
| `availableInventory` | `totalAvailable`, `byType`, `newArrivals` (last 30 days); `featured[]`: `vehicleType`, `vehicleId`, `carId`, `vinNumber`, `make`, `model`, `year`, `sellingPrice`, `status` | Up to 5 vehicle cards, no photos |

Never filled: `quickActions.items`.

### Inspector

| Block | Fields | Suggested widget |
|---|---|---|
| `inspectionQueue` | `pendingInspections` (cars and motorcycles in stock with none in 365 days), `overdue` (those inspected before, over a year ago), `scheduledToday`, `scheduledThisWeek` (my `INSPECTION` calendar events) | Main call to action: "12 vehicles need inspection" |
| `personalStats` | `completedThisMonth`, `totalCompleted`, `passRate` (%), `avgRepairCost` | KPI cards |
| `vehicleStatus` | `needingInspection` (same as `pendingInspections`), `failedInspections`, `inMaintenance` | Counters |
| `assignedTasks` | `total`, `highPriority`, `dueToday` (completed tasks are included) | Counters |
| `locationSummary[]` | `locationId`, `locationName`, `vehicleCount`, `pendingInspections` | List by location: where to go first |
| `recentInspections[]` | `inspectionId`, `carId`, `vinNumber`, `make`, `model`, `inspectionDate`, `inspectionPass`, `estimatedRepairCost` | Up to 10 car inspections by anyone, not only mine |

Never filled: `personalStats.avgInspectionTime`.

### Finance

| Block | Fields | Suggested widget |
|---|---|---|
| `financialOverview` | `totalRevenue`, `totalExpenses` (purchases and repairs), `netProfit`, `profitMargin` (%), `cashFlow` (same value as net profit) | KPI cards, all-time figures |
| `transactions` | `completedThisMonth`; `recentTransactions[]`: `transactionId`, `transactionType`, `amount`, `transactionDate`, `description` | Latest 5 |
| `profitability` | `avgProfitPerVehicle`, `avgMargin`, `bestPerformingCategory` (body type); `vehicleProfitability[]`: `carId`, `vehicleType`, `vinNumber`, `make`, `model`, `sellingPrice`, and for admins only `purchasePrice`, `profit`, `margin` | Table of the 10 **oldest** sales; not a ranking |
| `aging` | `pendingDeposits` (active reservations with an unpaid deposit) | Counter that opens the reservations |
| `budgetTracking` | `totalBudget`, `spent`, `remaining`, `utilizationRate` | Progress bar. The budget is a server setting and may be missing |

Never filled: `aging.overduePayments`, `aging.overdueAmount`, `transactions.pendingCount`, `transactions.pendingAmount`.

### Store manager

| Block | Fields | Suggested widget |
|---|---|---|
| `locationOverview` | `totalLocations`, `managedLocations`, `totalCapacity`, `currentOccupancy`, `utilizationRate` (%) | KPI cards, overall gauge |
| `vehicleDistribution` | `byLocation`, `byStatus`, `motorcyclesByStatus`, `byType` | Bars |
| `movements` | `todayMovements`, `thisWeekMovements`; `recentMovements[]`: `movementId`, `vehicleType`, `vehicleId`, `carId`, `vinNumber`, `fromLocation`, `toLocation`, `movedAt`, `movedBy` | Timeline of the latest 5 |
| `capacityAlerts` | `nearFullLocations` (above 85 %), `underutilizedLocations` (below 30 %); `recommendations[]`: `type` (`NEAR_FULL`, `UNDERUTILIZED`), `locationName`, `message`, `currentOccupancy`, `capacity` | Alert cards |
| `maintenanceStatus` | `vehiclesInMaintenance`, `byLocation` | Counter and list |
| `performance` | `avgTurnoverDays` (purchase to sale, last 12 months), `fastestMovingCategory`, `slowestMovingCategory` (body type or `MOTORCYCLE`; missing with fewer than two categories) | "Sold in 47 days on average" |

Never filled: `movements.pendingTransfers`, `maintenanceStatus.avgMaintenanceTime`.

---

## 12. Administration

| Record | Fields | Notes |
|---|---|---|
| Role | `name`, `description`, `isSystem`, `permissions` | Six fixed roles, read-only |
| Permission | `resource`, `action`, `name` (`cars:write`), `group`, `description` | 75 fixed permissions, read-only; group by `group` |
| Custom permission | `employeeId`, `employeeName`, `employeeEmail`, `permissionId`, `permissionName`, `permissionResource`, `permissionAction`, `grantedBy`, `grantedByName`, `reason` | Extra permission for one employee. Form: permission ●, reason ○ (#255) |
| Data scope | `employeeId`, `scopeType`, `scopeValue`, `effect`, `description` | Limits which records an employee sees: a location, a department, or only their own |
| Record access (ACL) | `resourceType`, `resourceId`, `subjectType`, `subjectId`, `access`, `reason`, `grantedBy` | Shares one record with an employee or role |
| Audit log | `category`, `entityId`, `action`, `level`, `performedById`, `performedByName`, `details`, `createdAt` | Read-only. Filters: category, level, action, record id, person. No date filter |
| Notification template | `name`, `channel`, `locale`, `version`, `subject`, `content`, `variables`, `createdByEmployeeId` | Text with `{{placeholders}}` |

---

## 13. Files

| Type | Extensions | Max size |
|---|---|:--:|
| Image | jpg, jpeg, png, gif, bmp, webp | 10 MB |
| PDF | pdf | 20 MB |
| Excel | xls, xlsx, xlsm, xlsb | 15 MB |
| CSV | csv | 10 MB |
| Document | doc, docx, txt, rtf, odt | 15 MB |
| Other | any | 10 MB |

iPhone HEIC photos are not in the image list, so convert them before uploading. A batch upload can partly fail: `totalFiles`, `successCount`, `failureCount`, `successfulUploads`, `failures` (`filename`, `errorMessage`). Design a per-file result.

**File record:** `fileId`, `originalFilename`, `fileType`, `mimeType`, `fileSize`, `fileExtension`, `publicUrl`, `uploadSource`, `uploadedBy`, `status`, `metadataJson`.

Records return document **URLs only**, without file names. Showing "RC-book.pdf" needs one extra call (`POST /files/batch-metadata`).

---

## 14. Enums

Colours are suggestions; use one mapping everywhere.

| Enum | Values |
|---|---|
| `CarStatus` | `AVAILABLE` green · `RESERVED` amber · `SOLD` grey · `MAINTENANCE` blue |
| `MotorcycleStatus` | The four above, plus `INSPECTION_PENDING` violet · `ON_HOLD` amber · `DAMAGED` red · `TRANSFER_PENDING` violet · `EXPORTED` grey |
| `InquiryStatus` | `OPEN` blue · `IN_PROGRESS` amber · `RESPONDED` green · `CLOSED` grey |
| `ReservationStatus` | `PENDING` violet · `CONFIRMED` blue · `FULFILLED` green · `EXPIRED` red · `CANCELLED` grey |
| `TaskStatus` | `TODO` grey · `IN_PROGRESS` blue · `REVIEW` amber · `DONE` green |
| `TaskPriority` | `LOW` grey · `MEDIUM` amber · `HIGH` red |
| `ClientStatus` | `ACTIVE` green · `INACTIVE` grey |
| `EmployeeStatus` | `ACTIVE` green · `INACTIVE` grey · `SUSPENDED` red |
| `TransactionType` | `PURCHASE`, `REPAIR`, `DEPOSIT`, `SALE`, `REFUND`, `FEE` |
| `PaymentMethod` | `CASH`, `LOAN`, `CHEQUE`, `ONLINE` |
| `FuelType` | `PETROL`, `DIESEL`, `ELECTRIC`, `HYBRID`, `CNG`, `LPG` |
| `TransmissionType` | `MANUAL`, `AUTOMATIC`, `AMT`, `CVT`, `DCT` |
| `MotorcycleVehicleType` | `MOTORCYCLE`, `SCOOTER`, `SPORT_BIKE`, `CRUISER`, `OFF_ROAD`, `TOURING`, `NAKED`, `CAFE_RACER`, `DIRT_BIKE`, `MOPED` |
| `CoolingSystem` | `AIR_COOLED`, `LIQUID_COOLED`, `OIL_COOLED`, `AIR_OIL_COOLED` |
| `VehicleType` | `CAR`, `MOTORCYCLE` |
| `RoleType` | `SUPER_ADMIN`, `ADMIN`, `SALES`, `INSPECTOR`, `FINANCE`, `STORE_MANAGER` |
| `NotificationSeverity` | `INFO`, `WARN`, `CRITICAL` |
| `NotificationChannel` | `IN_APP`, `EMAIL`, `PUSH` |
| `PushPlatform` | `ANDROID`, `IOS` |
| `AuditLevel` | `INFO`, `REGULAR`, `HIGH`, `CRITICAL` |
| `AuditCategory` | `CAR`, `MOTORCYCLE`, `FINANCIAL_TRANSACTION`, `SALE`, `RESERVATION`, `INQUIRY`, `CLIENT`, `EMPLOYEE`, `INSPECTION`, `STORAGE_LOCATION`, `TASK`, `SYSTEM` |
| `ScopeType` / `ScopeEffect` | `LOCATION`, `DEPARTMENT`, `ASSIGNMENT` / `INCLUDE`, `EXCLUDE` |
| `AccessLevel` | `READ`, `WRITE`, `ADMIN` |
| `ResourceType` / `SubjectType` | `CAR`, `CLIENT`, `INQUIRY`, `RESERVATION`, `SALE`, `TRANSACTION` / `ROLE`, `EMPLOYEE` |
| `FileStatus` | `ACTIVE`, `DELETED`, `ARCHIVED` |

For table-level SQL details see [DATABASE_DESIGN.md](../DATABASE_DESIGN.md). For every endpoint and its permission see [FRONTEND_IMPLEMENTATION_PLAN.md](../FRONTEND_IMPLEMENTATION_PLAN.md#appendix-b--endpoint-index).
