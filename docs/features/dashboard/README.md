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
- Expiring reservations, inspections due, capacity warnings

### SALES Dashboard
**Widgets** (`SalesDashboardResponse`): `personalStats`, `pipeline`, `performance`, `quickActions`, `availableInventory`, `notifications`

**Key Metrics**:
- Active inquiries, conversions, sales, commission
- Inquiries by status, follow-ups due
- Monthly sales vs target, conversion rate
- Pending responses, expiring reservations

### INSPECTOR Dashboard
**Widgets** (`InspectorDashboardResponse`): `inspectionQueue`, `personalStats`, `vehicleStatus`, `assignedTasks`, `locationSummary`, `recentInspections`, `notifications`

**Key Metrics**:
- Pending/scheduled/overdue inspections
- Inspections completed, pass rate, avg time
- Vehicles needing inspection, failed inspections
- High priority tasks, tasks due today

### FINANCE Dashboard
**Widgets** (`FinanceDashboardResponse`): `financialOverview`, `transactions`, `profitability`, `aging`, `budgetTracking`, `notifications`

**Key Metrics**:
- Total revenue, expenses, net profit, profit margin
- Pending transactions, recent payments
- Avg profit per vehicle, margins, ROI
- Profitability rows (`profitability`) carry `carId` (the vehicle id of either kind) and `vehicleType` (`CAR` / `MOTORCYCLE`); motorcycle sales no longer break the dashboards (admin recent-activity text reads "Motorcycle <VIN> sold…")
- Overdue payments, pending deposits
- Budget spent vs remaining

### STORE_MANAGER Dashboard
**Widgets** (`StoreManagerDashboardResponse`): `locationOverview`, `vehicleDistribution`, `movements`, `capacityAlerts`, `maintenanceStatus`, `performance`, `notifications`

**Key Metrics**:
- Total/managed locations, capacity, utilization
- Vehicles by location and status
- Recent movements, pending transfers
- Near-full/underutilized locations
- Vehicles in maintenance, avg maintenance time

## Data Scopes

All five dashboards and `/dashboard/me` apply the requesting employee's data scopes (`LOCATION`, `ASSIGNMENT`,
`DEPARTMENT`) to every widget, using the same rules as the underlying modules (vehicles and locations by storage
location; inquiries, tasks, sales and events by owner; clients and reservations by "my clients"; ledger rows by the
vehicle's location). See the module table in [rbac/README.md §6](../../rbac/README.md#6-data-scopes-by-module).
Personal widgets (sales personal stats/pipeline/performance/quick actions, inspector personal stats/assigned
tasks/recent inspections, notifications) already count only the requesting employee's records. `SUPER_ADMIN` and
employees without scopes see company-wide figures. Because results differ per employee, dashboards are cached per
employee and cleared whenever scopes, roles, permissions or ACLs change (see Caching).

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
  "recentActivities": [{ "id", "type", "description", "entityType", "entityId", "timestamp", "performedBy" }]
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
