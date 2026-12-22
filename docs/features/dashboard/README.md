# Dashboard System

Role-based dashboard providing personalized metrics and actions for each user role.

## API Endpoints

| Role | Endpoint | Access |
|------|----------|--------|
| Admin | `GET /api/v1/dashboard/admin` | `SUPER_ADMIN`, `ADMIN` |
| Sales | `GET /api/v1/dashboard/sales` | `SALES`, `ADMIN`, `SUPER_ADMIN` |
| Inspector | `GET /api/v1/dashboard/inspector` | `INSPECTOR`, `ADMIN`, `SUPER_ADMIN` |
| Finance | `GET /api/v1/dashboard/finance` | `FINANCE`, `ADMIN`, `SUPER_ADMIN` |
| Store Manager | `GET /api/v1/dashboard/store-manager` | `STORE_MANAGER`, `ADMIN`, `SUPER_ADMIN` |
| Current User | `GET /api/v1/dashboard/me` | All authenticated users (auto-detects role) |

All endpoints return the standard envelope `{ success, message, data, timestamp }`.

### Current User Dashboard (`GET /api/v1/dashboard/me`)

Returns a role-discriminated `CurrentUserDashboardResponse`. The dashboard is chosen for the employee's
**highest-privilege role** (deterministic order: `SUPER_ADMIN` > `ADMIN` > `SALES` > `INSPECTOR` > `FINANCE` > `STORE_MANAGER`,
i.e. `RoleType` declaration order), so an employee with several roles always gets the same dashboard.

```json
{
  "success": true,
  "message": "Dashboard retrieved successfully",
  "data": {
    "dashboardType": "SALES",
    "role": "SALES",
    "data": { "personalStats": { }, "pipeline": { }, "performance": { }, "quickActions": { }, "availableInventory": { }, "notifications": { } }
  },
  "timestamp": "2026-12-04T10:15:30Z"
}
```

| `dashboardType` | `data` type | Chosen for role |
|-----------------|-------------|-----------------|
| `ADMIN` | `AdminDashboardResponse` | `SUPER_ADMIN`, `ADMIN` |
| `SALES` | `SalesDashboardResponse` | `SALES` |
| `INSPECTOR` | `InspectorDashboardResponse` | `INSPECTOR` |
| `FINANCE` | `FinanceDashboardResponse` | `FINANCE` |
| `STORE_MANAGER` | `StoreManagerDashboardResponse` | `STORE_MANAGER` |

Clients should switch on `dashboardType` (not on `role`) to decide how to render `data`.

## Enums Used

Labels for every enum are available from `GET /api/v1/meta/enums`.

### CarStatus
`AVAILABLE`, `RESERVED`, `SOLD`, `MAINTENANCE`

### InquiryStatus
`OPEN`, `IN_PROGRESS`, `RESPONDED`, `CLOSED`

### ReservationStatus
`PENDING`, `CONFIRMED`, `FULFILLED`, `EXPIRED`, `CANCELLED`

### TaskPriority
`LOW`, `MEDIUM`, `HIGH`

### TaskStatus
`TODO`, `IN_PROGRESS`, `REVIEW`, `DONE`

### NotificationSeverity
`INFO`, `WARN`, `CRITICAL`

### TransactionType
`PURCHASE`, `REPAIR`, `DEPOSIT`, `SALE`, `REFUND`, `FEE`

### ScopeType
`LOCATION`, `DEPARTMENT`, `ASSIGNMENT`

## Dashboard Data by Role

### ADMIN Dashboard
**Widgets** (`AdminDashboardResponse`): `overview`, `revenue`, `inventory`, `recentActivities`, `topEmployees`, `alerts`, `notifications`

**Key Metrics**:
- Total/available/reserved/sold cars
- Monthly/YTD revenue, revenue trends
- Inventory by status, total value, aging inventory
- Employee performance, top performers
- Expiring reservations, capacity warnings (inspections due: not available)

### SALES Dashboard
**Widgets** (`SalesDashboardResponse`): `personalStats`, `pipeline`, `performance`, `quickActions`, `availableInventory`, `notifications`

**Key Metrics**:
- Active inquiries, conversions, sales, commission
- Inquiries by status (follow-ups: not available)
- Monthly sales vs configured target, conversion rate
- Pending responses, expiring reservations

### INSPECTOR Dashboard
**Widgets** (`InspectorDashboardResponse`): `inspectionQueue`, `personalStats`, `vehicleStatus`, `assignedTasks`, `locationSummary`, `recentInspections`, `notifications`

**Key Metrics**:
- Inspection queue (pending, overdue, scheduled) and personal stats
- Failed inspections, cars in maintenance
- High priority tasks, tasks due today

### FINANCE Dashboard
**Widgets** (`FinanceDashboardResponse`): `financialOverview`, `transactions`, `profitability`, `aging`, `budgetTracking`, `notifications`

**Key Metrics**:
- Total revenue, expenses, net profit, profit margin
- Recent transactions (pending: not available)
- Avg profit per vehicle, average margin, best-performing body type
- Profitability rows (`profitability`) carry `carId` (the vehicle id of either kind) and `vehicleType` (`CAR` / `MOTORCYCLE`); motorcycle sales no longer break the dashboards (admin recent-activity text reads "Motorcycle <VIN> sold…")
- Budget spent vs configured budget · reservations with an unpaid deposit

### STORE_MANAGER Dashboard
**Widgets** (`StoreManagerDashboardResponse`): `locationOverview`, `vehicleDistribution`, `movements`, `capacityAlerts`, `maintenanceStatus`, `performance`, `notifications`

**Key Metrics**:
- Total/managed locations, capacity, utilization
- Vehicles by location and status
- Movements today / this week, recent movements
- Near-full/underutilized locations
- Vehicles in maintenance, by location

## Live and not-available fields

Every figure is computed from data. Fields that have no data source yet are **`null`** (the frontend should show
"—" / "not available"), never a made-up number. On an empty database the other figures are `0` or empty lists.

| Dashboard | Field | Value |
|-----------|-------|-------|
| Admin | `alerts.inspectionsDue` | Live: cars and motorcycles in stock with no inspection in the last 365 days |
| Sales | `pipeline.followUpToday`, `pipeline.followUpThisWeek`, `quickActions.followUpsDue` | Live: my `OPEN` / `IN_PROGRESS` leads with a `followUpDate` up to today / up to Sunday (late ones included); `followUpsDue` = today |
| Sales | `performance.monthlyTarget`, `performance.targetProgress` | From `dashboard.sales.monthly-target` (`DASHBOARD_SALES_MONTHLY_TARGET`); `null` when not configured |
| Sales | `personalStats.activeReservations` | Live: active (`PENDING`/`CONFIRMED`) reservations of the employee's clients (clients with an inquiry assigned to them) |
| Inspector | `inspectionQueue.*` | Live: `pendingInspections` = vehicles in stock with no inspection in the last 365 days, `overdue` = those of them inspected before, `scheduledToday` / `scheduledThisWeek` = `INSPECTION` calendar events the inspector attends |
| Inspector | `personalStats.completedThisMonth`, `totalCompleted`, `passRate`, `avgRepairCost` | Live: the employee's car and motorcycle inspections (both record the inspector since V38); `avgInspectionTime` is `null` (duration not recorded) |
| Inspector | `vehicleStatus.needingInspection` | Live: same as `inspectionQueue.pendingInspections` (cars follow the rule of `/car-inspections/requiring-inspection`) |
| Inspector | `locationSummary[].pendingInspections` | Live: the pending vehicles at that location |
| Finance | `transactions.pendingCount`, `transactions.pendingAmount` | `null`: ledger rows have no status |
| Finance | `profitability.avgMargin` | Live: average margin of sales whose vehicle purchase price is known; `null` without such sales |
| Finance | `profitability.bestPerformingCategory` | Live: car body type with the highest total profit; `null` without car sales |
| Finance | `aging.pendingDeposits` | Live: active reservations with an unpaid deposit |
| Finance | `aging.overduePayments`, `aging.overdueAmount` | `null`: payments have no due dates |
| Finance, Admin | `profitability.vehicleProfitability[].purchasePrice`, `profit`, `margin`; `inventory.agingInventory[].purchasePrice` | Administrators only (`inventory:value`), left out for everyone else |
| Finance | `budgetTracking.totalBudget`, `remaining`, `utilizationRate` | From `dashboard.finance.total-budget` (`DASHBOARD_FINANCE_TOTAL_BUDGET`); `null` when not configured. `spent` is always live |
| Store manager | `locationOverview.managedLocations` | Live: locations in the employee's data scope (locations are not assigned to managers) |
| Store manager | `movements.todayMovements`, `thisWeekMovements`, `recentMovements` | Live: car and motorcycle movements (last 30 days for the list; each item has `vehicleType` and `vehicleId`; `carId` only for cars) |
| Store manager | `movements.pendingTransfers` | `null`: moves are immediate |
| Store manager | `maintenanceStatus.byLocation` | Live: cars and motorcycles in maintenance per location name (`Unassigned` without a location) |
| Store manager | `performance.*` | Live, sales of the last 12 months: average days from purchase to sale, and the fastest and slowest category (car body type or `MOTORCYCLE`; `null` with fewer than two) |
| Store manager | `maintenanceStatus.avgMaintenanceTime` | `null`: maintenance start and end are not recorded |

## Cars and motorcycles

The inventory and inspection widgets cover both vehicle types. Existing car fields keep their meaning; motorcycle
figures and per-type breakdowns sit next to them (additive, no field was renamed):

| Dashboard | Field | Contents |
|-----------|-------|----------|
| Admin | `overview.totalCars`, `availableCars`, `reservedCars` | cars only (unchanged) |
| Admin | `overview.totalMotorcycles`, `availableMotorcycles`, `reservedMotorcycles` | motorcycles |
| Admin | `overview.totalVehicles`, `availableVehicles`, `reservedVehicles` | cars + motorcycles |
| Admin | `inventoryHealth.byStatus` / `motorcyclesByStatus` | cars by status / motorcycles by status |
| Admin, Store manager | `inventoryHealth.byType`, `vehicleDistribution.byType` | vehicles in stock per type (`CAR`, `MOTORCYCLE`; motorcycles exclude `SOLD` and `EXPORTED`) |
| Admin | `inventoryHealth.totalValue`, `avgAge`, `agingInventory` | both types; aging items carry `vehicleType` and `vehicleId` (`carId` only for cars) |
| Sales | `inventory.totalAvailable`, `byType`, `newArrivals`, `featured` | both types; featured items carry `vehicleType` and `vehicleId` |
| Store manager | `vehicleDistribution.byStatus` / `motorcyclesByStatus` | cars / motorcycles by status |
| Inspector, Store manager | `vehicleStatus.failedInspections`, `inMaintenance`, `maintenanceStatus.vehiclesInMaintenance` | both types |

All motorcycle figures follow the employee's location scope, like the car figures.

## Data Scopes

All five dashboards and `/dashboard/me` apply the requesting employee's data scopes (`LOCATION`, `ASSIGNMENT`,
`DEPARTMENT`) to every widget, using the same rules as the underlying modules (vehicles and locations by storage
location; inquiries, tasks, sales and events by owner; clients and reservations by "my clients"; ledger rows by the
vehicle's location). See the module table in [rbac/README.md §6](../../rbac/README.md#6-data-scopes-by-module).
Personal widgets (sales personal stats/pipeline/performance/quick actions, inspector personal stats/assigned
tasks/recent inspections, notifications) already count only the requesting employee's records. `SUPER_ADMIN` and
employees without scopes see company-wide figures. Because results differ per employee, dashboards are cached per
employee and cleared whenever scopes, roles, permissions or ACLs change (see Caching).

## How the Figures Are Computed

![How a dashboard is computed](../../images/dashboard-queries.png)

`DashboardQueries` (`service/dashboard`) computes every figure in the database: counts, sums and averages are
aggregate queries (per-month figures one `GROUP BY` query), and lists (recent sales, aging stock, featured vehicles,
recent movements, top sellers) are bounded pages. The scope is applied inside those queries as a `Specification`, so a
dashboard needs the same number of SQL statements whether the company has ten sales or a million
(`DashboardJpaTest` checks this; `DashboardIT` runs the queries on MySQL). No widget loads a whole table.

## Response Structure

All dashboards return role-specific data objects (see `dto/response/dashboard/*.java`). Common patterns:

**Notifications** (`notifications` widget, all roles — `AdminDashboardResponse.NotificationsWidget`):
```json
{
  "unreadCount": 12,
  "recent": [{ "id", "type", "subject", "body", "entityType", "entityId", "severity", "createdAt", "isRead" }]
}
```

**Activities** (admin dashboard only):
```json
{
  "recentActivities": [{ "id", "type", "description", "amount", "entityType", "entityId", "timestamp", "performedBy" }]
}
```

> **Date fields inside dashboard widgets** (`createdAt`, `timestamp`, `transactionDate`,
> `inspectionDate`) are pre-formatted **strings** (`yyyy-MM-dd'T'HH:mm:ss'Z'`, UTC, ending in `Z` like every other
> API timestamp; `inspectionDate` is `yyyy-MM-dd`). They are formatted by the service rather than the global
> `LocalDateTime` → `...Z` serializer, but the result is the same UTC ISO-8601 shape.

## Authorization

Each endpoint validates:
1. User authentication via JWT
2. Role-based access via `@PreAuthorize` (see the endpoint table; `/me` requires only `isAuthenticated()`)

## Caching

- Role dashboards are cached in Redis per employee (`@Cacheable`, key = employee ID) in the caches
  `adminDashboard`, `salesDashboard`, `inspectorDashboard`, `financeDashboard`, `storeManagerDashboard`.
- Eviction: `DashboardCacheEvictionAspect` clears all five dashboard caches after any successful write-style method
  (`create*`, `update*`, `delete*`, `move*`, `assign*`, `cancel*`, `convert*`, `expire*`, `mark*`, `increment*`, `add*`,
  `remove*`) of a `service.impl.*ServiceImpl`, `service.impl.notifications.*ServiceImpl` or `service.impl.rbac.*ServiceImpl`
  class (the last covers data-scope, role, permission and ACL changes). It runs after the transaction commits;
  cache errors are logged and never fail the write. Dashboards are therefore refreshed on the next read after a write.
- TTL: 5 minutes for all five caches (`RedisConfig`) — only the fallback now (e.g. for changes made outside the service layer).
- `GET /dashboard/me` calls the role builders through the Spring proxy (`@Lazy self`), so it is served from and populates
  the same caches as the role endpoints.
