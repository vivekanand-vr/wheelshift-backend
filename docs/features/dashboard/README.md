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
`PENDING`, `CONFIRMED`, `EXPIRED`, `CANCELLED`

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

> **Current behavior:** dashboard queries do **not** apply employee data scopes (`LOCATION`, `DEPARTMENT`,
> `ASSIGNMENT`). Personal widgets (sales personal stats/pipeline/performance/quick actions, inspector personal
> stats/assigned tasks/recent inspections, notifications) are filtered by the requesting employee's ID; all other
> widgets show company-wide figures. Access is controlled only by the role checks in the table above.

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
> `inspectionDate`) are pre-formatted **strings** (`yyyy-MM-dd'T'HH:mm:ss`, UTC, no `Z` suffix;
> `inspectionDate` is `yyyy-MM-dd`). They are not covered by the global `LocalDateTime` → `...Z` serializer,
> so clients should parse them as UTC. The envelope `timestamp` does carry `Z`.

## Authorization

Each endpoint validates:
1. User authentication via JWT
2. Role-based access via `@PreAuthorize` (see the endpoint table; `/me` requires only `isAuthenticated()`)

## Caching

- Role dashboards are cached in Redis per employee (`@Cacheable`, key = employee ID) in the caches
  `adminDashboard`, `salesDashboard`, `inspectorDashboard`, `financeDashboard`, `storeManagerDashboard`.
- TTL: 5 minutes for all five caches (`RedisConfig`). There is no event-driven invalidation today — data can be up
  to 5 minutes stale (`CacheInvalidationService.invalidateDashboards()` exists but is not called by any write path).
- `GET /dashboard/me` builds its response by calling the role builders internally, so it is not served from these caches.
