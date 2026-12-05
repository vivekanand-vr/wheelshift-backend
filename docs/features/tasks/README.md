# Task Management System

## Overview

Comprehensive task management system for creating, assigning, tracking, and managing tasks with robust filtering, search capabilities, and statistics.

## Core Components

1. **Task CRUD** - Create, read, update, delete operations
2. **Assignment** - Assign tasks to employees
3. **Status Tracking** - Track progress through workflow stages
4. **Priority Management** - Categorize by urgency (LOW, MEDIUM, HIGH)
5. **Advanced Search** - Multi-criteria filtering
6. **Statistics** - Task metrics and insights
7. **Overdue Detection** - Track and identify overdue tasks
8. **Kanban Board** - All four status columns in one call (`GET /tasks/board`)
9. **Allowed Actions** - `GET /tasks/{id}` tells the client which actions the current user may perform

## Task Properties

### Enums

**TaskStatus:**
- `TODO` - Pending, not started (default when `status` is omitted on create)
- `IN_PROGRESS` - Currently being worked on
- `REVIEW` - Completed, awaiting review
- `DONE` - Completed and approved

![Task status state machine](../../images/task-status-fsm.png)

*Task status transitions: the assignee may move `TODO → IN_PROGRESS → REVIEW`; managers (`SUPER_ADMIN`, `ADMIN`, `STORE_MANAGER`) may move a task to any status. `DONE` tasks cannot be deleted.*

> **Known gap:** these transition rules are only **advertised** through `allowedActions` (`CHANGE_STATUS:<STATUS>`).
> The server does **not** enforce them on `PUT /tasks/{id}/status` — any authenticated user can currently set any
> status. Clients must only offer the transitions listed in `allowedActions`.

**TaskPriority:**
- `LOW` - Low priority
- `MEDIUM` - Medium priority (default when `priority` is omitted on create)
- `HIGH` - High priority

### Fields

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| id | Long | Auto | Unique identifier |
| title | String | Yes | Task title (max 128 chars) |
| description | String | No | Detailed description |
| status | TaskStatus | No | Current status (defaults to `TODO`) |
| assigneeId | Long | No | Assigned employee ID |
| assigneeName | String | Read-only | Assigned employee name |
| dueDate | LocalDateTime | No | Task deadline (UTC, ISO-8601 with `Z`) |
| priority | TaskPriority | No | Priority level (defaults to `MEDIUM`) |
| tags | List\<String\> | No | Custom tags |
| attachmentFileIds | List\<String\> | No | IDs of uploaded attachment files |
| attachmentFileUrls | List\<String\> | Read-only | Signed, expiring URLs for the attachments (usable without a JWT) |
| allowedActions | List\<String\> | Read-only | Only on `GET /tasks/{id}`: `EDIT`, `CHANGE_STATUS:<STATUS>`, `ASSIGN`, `DELETE` (omitted in lists) |
| createdAt | LocalDateTime | Auto | Creation timestamp (UTC, with `Z`) |
| updatedAt | LocalDateTime | Auto | Last update timestamp (UTC, with `Z`) |

### Allowed Actions (`GET /api/v1/tasks/{id}`)

Computed by `AllowedActionsService.forTask()` from the caller's roles and whether they are the assignee:

| Caller | `EDIT` | `CHANGE_STATUS:<STATUS>` | `ASSIGN` | `DELETE` |
|--------|--------|--------------------------|----------|----------|
| Manager (`SUPER_ADMIN`, `ADMIN`, `STORE_MANAGER`) | ✅ | every status except the current one | ✅ | ✅ unless status is `DONE` |
| Assignee (non-manager) | ✅ | `TODO→IN_PROGRESS`, `IN_PROGRESS→REVIEW` only | — | — |
| Anyone else | — | — | — | — |

```json
"allowedActions": ["EDIT", "CHANGE_STATUS:REVIEW"]
```

## Quick Start

### Create a Task

```bash
POST /api/v1/tasks
Content-Type: application/json

{
  "title": "Complete vehicle inspection",
  "description": "Full safety and mechanical inspection",
  "status": "TODO",
  "assigneeId": 15,
  "dueDate": "2026-12-30T17:00:00Z",
  "priority": "HIGH",
  "tags": ["inspection", "urgent"]
}
```

### Search Tasks

```bash
# Multi-criteria search (sortable: sort=field,asc|desc)
GET /api/v1/tasks/search?status=IN_PROGRESS&priority=HIGH&page=0&size=20&sort=dueDate,asc

# By employee
GET /api/v1/tasks/employee/15?page=0&size=20

# By status
GET /api/v1/tasks/status/TODO?page=0&size=20

# Overdue tasks
GET /api/v1/tasks/overdue?page=0&size=20

# Kanban board (all columns in one call)
GET /api/v1/tasks/board?assigneeId=15&priority=HIGH&columnLimit=100&doneLimit=20
```

### Update Task

```bash
# Update entire task
PUT /api/v1/tasks/42
Content-Type: application/json
{
  "title": "Updated title",
  "status": "IN_PROGRESS",
  "priority": "MEDIUM"
}

# Update status only (any authenticated user)
PUT /api/v1/tasks/42/status
Content-Type: application/json
{ "status": "DONE" }

# Assign to employee (SUPER_ADMIN, ADMIN, STORE_MANAGER)
PUT /api/v1/tasks/42/assign
Content-Type: application/json
{ "employeeId": 20 }
```

Both return `200` with `ApiResponse<Void>` (`data: null`). The legacy query parameters
(`?status=DONE`, `?employeeId=20`) are **deprecated** but still accepted; if both are sent, the body wins.
A missing value returns `400`; a body without the field returns `422`.

### Code Examples

```java
@Autowired
private TaskService taskService;

// Create task
TaskRequest request = TaskRequest.builder()
    .title("Complete vehicle inspection")
    .description("Full safety check")
    .status(TaskStatus.TODO)
    .assigneeId(15L)
    .dueDate(LocalDateTime.now().plusDays(3))
    .priority(TaskPriority.HIGH)
    .tags(List.of("inspection", "urgent"))
    .build();
TaskResponse task = taskService.createTask(request);

// Search tasks
PageResponse<TaskResponse> results = taskService.searchTasks(
    null,                       // search text (title/description)
    15L,                        // assignedToId
    TaskStatus.IN_PROGRESS,     // status
    TaskPriority.HIGH,          // priority
    LocalDate.now(),            // startDate
    LocalDate.now().plusDays(7), // endDate
    0,                          // page
    20                          // size
);

// Update status
taskService.updateTaskStatus(42L, TaskStatus.DONE);

// Assign task
taskService.assignTask(42L, 20L);

// Get statistics
TaskStatisticsResponse stats = taskService.getTaskStatistics();

// Kanban board
TaskBoardResponse board = taskService.getTaskBoard(null, null, 100, 20);
```

## API Endpoints

Roles: **Auth** = any authenticated employee; **SA, AD, SM** = `SUPER_ADMIN`, `ADMIN`, `STORE_MANAGER`.

| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| **CRUD Operations** |
| POST | `/api/v1/tasks` | Auth | Create task |
| PUT | `/api/v1/tasks/{id}` | Auth | Update task |
| GET | `/api/v1/tasks/{id}` | Auth | Get task by ID (includes `allowedActions`) |
| GET | `/api/v1/tasks` | Auth | Get all tasks (paginated; optional `search`) |
| DELETE | `/api/v1/tasks/{id}` | SA, AD, SM | Delete task (200; `DONE` tasks → 409 `TASK_DONE_CANNOT_DELETE`) |
| **Search & Filter** |
| GET | `/api/v1/tasks/search` | Auth | Multi-criteria search |
| GET | `/api/v1/tasks/employee/{employeeId}` | Auth | Get tasks by employee (optional `search`) |
| GET | `/api/v1/tasks/status/{status}` | Auth | Get tasks by status |
| GET | `/api/v1/tasks/priority/{priority}` | Auth | Get tasks by priority |
| GET | `/api/v1/tasks/overdue` | Auth | Get overdue tasks (`dueDate` in the past and not `DONE`) |
| GET | `/api/v1/tasks/board` | Auth | Kanban board — all status columns in one response |
| **Management** |
| PUT | `/api/v1/tasks/{id}/status` | Auth | Update task status — body `{ "status": "REVIEW" }` |
| PUT | `/api/v1/tasks/{id}/assign` | SA, AD, SM | Assign task — body `{ "employeeId": 20 }` |
| GET | `/api/v1/tasks/statistics` | SA, AD, SM | Get task statistics |

All paginated endpoints accept `page` (0-based, default 0), `size` (default 20, max 100) and
`sort=field,asc|desc` (repeatable; unknown field → 400 `INVALID_SORT_FIELD`). Default order is `createdAt` descending
(`/overdue`: `dueDate` ascending).

### Search Parameters

`GET /api/v1/tasks/search` supports:
- `search` (String) - Text search in title and description
- `assignedToId` (Long) - Filter by assignee
- `status` (TaskStatus) - Filter by status
- `priority` (TaskPriority) - Filter by priority
- `startDate` (LocalDate) - Filter by created after
- `endDate` (LocalDate) - Filter by created before
- `page` (int) - Page number (default: 0)
- `size` (int) - Page size (default: 20, max 100)
- `sort` (String) - e.g. `dueDate,asc`

### Board Parameters

`GET /api/v1/tasks/board` supports:
- `assigneeId` (Long) - Only tasks assigned to this employee
- `priority` (TaskPriority) - Only tasks with this priority
- `columnLimit` (int, default 100, clamped 1–200) - Max tasks returned per open column (`TODO`, `IN_PROGRESS`, `REVIEW`)
- `doneLimit` (int, default 20, clamped 0–100) - Max tasks returned in `DONE`

Open columns are ordered by `dueDate` ascending (undated last); `DONE` holds the most recently updated tasks.
`totals` always contains the full count per status, even when a column is truncated.

## Use Cases & Integration

### Kanban Board View
```
Display tasks grouped by status columns
- Fetch: GET /api/v1/tasks/board (one call; columns + totals)
- Drag & drop: PUT /api/v1/tasks/{id}/status  { "status": "IN_PROGRESS" }
- Only allow drops listed in GET /api/v1/tasks/{id} → allowedActions (CHANGE_STATUS:<STATUS>)
- Visual workflow: TODO → IN_PROGRESS → REVIEW → DONE
```

### Employee Dashboard
```
Show employee's assigned tasks
- My Tasks: GET /api/v1/tasks/employee/{employeeId}
- Overdue Count: GET /api/v1/tasks/overdue
- Filter by status for active tasks
```

### Advanced Search Interface
```
Multi-criteria search form
- Endpoint: GET /api/v1/tasks/search
- Filters: status, priority, date range, assignee
- Results: Paginated task list
```

### Task Statistics Widget
```
Display task metrics (SUPER_ADMIN, ADMIN, STORE_MANAGER only)
- Endpoint: GET /api/v1/tasks/statistics
- Charts: Status distribution (statusCounts), priority breakdown (priorityCounts)
- Metrics: totalTasks, overdueTasks
```

## Error Handling

| Code | Description | Example |
|------|-------------|---------|
| 400 | Bad Request | Missing `status`/`employeeId` on action endpoints, invalid enum value or malformed JSON (`MALFORMED_REQUEST`), unknown sort field (`INVALID_SORT_FIELD`) |
| 401 | Unauthorized | `AUTHENTICATION_REQUIRED` (no token), `TOKEN_EXPIRED`, `INVALID_TOKEN` |
| 403 | Forbidden | Non-manager calling assign, statistics or delete (`ACCESS_DENIED`); scoped employee touching a task assigned to someone else (`DATA_SCOPE_DENIED`) |
| 404 | Not Found | Task ID doesn't exist, employee not found |
| 409 | Business rule | Deleting a `DONE` task (`TASK_DONE_CANNOT_DELETE`) |
| 422 | Validation | `@Valid` body errors (e.g. blank title) |

Errors are **not** wrapped in the `ApiResponse` envelope; they use `ErrorResponse`:

**Error Response:**
```json
{
  "type": "about:blank",
  "title": "Resource Not Found",
  "status": 404,
  "detail": "Task not found with id: '42'",
  "instance": "/api/v1/tasks/42",
  "code": "RESOURCE_NOT_FOUND",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

**Validation Error (422):**
```json
{
  "type": "about:blank",
  "title": "Validation Failed",
  "status": 422,
  "detail": "One or more fields have validation errors",
  "instance": "/api/v1/tasks",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-12-04T10:30:00Z",
  "errors": [
    { "field": "title", "message": "Title is required", "rejectedValue": "" }
  ]
}
```

## Database Schema

```sql
-- Tasks table
CREATE TABLE tasks (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(128) NOT NULL,
    description TEXT,
    status VARCHAR(20) NOT NULL,
    assignee_id BIGINT,
    due_date TIMESTAMP,
    priority VARCHAR(20) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_tasks_assignee FOREIGN KEY (assignee_id) 
        REFERENCES employees(id) ON DELETE SET NULL
);

-- Task tags table
CREATE TABLE task_tags (
    task_id BIGINT NOT NULL,
    tag VARCHAR(50) NOT NULL,
    PRIMARY KEY (task_id, tag),
    CONSTRAINT fk_task_tags_task FOREIGN KEY (task_id) 
        REFERENCES tasks(id) ON DELETE CASCADE
);

-- Indexes
CREATE INDEX idx_tasks_status ON tasks(status);
CREATE INDEX idx_tasks_priority ON tasks(priority);
CREATE INDEX idx_tasks_assignee ON tasks(assignee_id);
CREATE INDEX idx_tasks_due_date ON tasks(due_date);
CREATE INDEX idx_tasks_created_at ON tasks(created_at);
```

## Implementation Classes

### Entities
- `Task` - Main task entity with JPA annotations

### DTOs
- `TaskRequest` - Create/update task request
- `StatusUpdateRequest<TaskStatus>` - `{ "status": … }` body for `PUT /{id}/status`
- `AssignEmployeeRequest` - `{ "employeeId": … }` body for `PUT /{id}/assign`
- `TaskResponse` - Task response with assignee name, attachment URLs and (detail only) `allowedActions`
- `TaskStatisticsResponse` - Statistics response
- `TaskBoardResponse` - Kanban board response

### Services
- `AllowedActionsService` - Computes `allowedActions` for `GET /tasks/{id}`

### Services
- `TaskService` - Interface
- `TaskServiceImpl` - Implementation with business logic

### Repositories
- `TaskRepository` - JPA repository with custom queries

### Controllers
- `TaskController` - REST endpoints

### Mappers
- `TaskMapper` - Entity ↔ DTO conversion

### Enums
- `TaskStatus` - Task workflow states
- `TaskPriority` - Priority levels

## Response Format

All responses use standard wrapper:

```json
{
  "success": true,
  "message": "Success",
  "data": { /* response data */ },
  "timestamp": "2026-12-04T10:30:00Z"
}
```

**Paginated Response:**
```json
{
  "success": true,
  "message": "Success",
  "data": {
    "content": [ /* array of tasks */ ],
    "pageNumber": 0,
    "pageSize": 20,
    "totalElements": 150,
    "totalPages": 8,
    "first": true,
    "last": false
  },
  "timestamp": "2026-12-04T10:30:00Z"
}
```

**Task Statistics Response** (`data` of `GET /tasks/statistics`):
```json
{
  "totalTasks": 150,
  "overdueTasks": 12,
  "statusCounts": {
    "TODO": 45,
    "IN_PROGRESS": 60,
    "REVIEW": 25,
    "DONE": 20
  },
  "priorityCounts": {
    "LOW": 30,
    "MEDIUM": 70,
    "HIGH": 50
  }
}
```

**Task Board Response** (`data` of `GET /tasks/board`):
```json
{
  "columns": {
    "TODO":        [ /* TaskResponse … */ ],
    "IN_PROGRESS": [ /* TaskResponse … */ ],
    "REVIEW":      [ /* TaskResponse … */ ],
    "DONE":        [ /* most recently updated, up to doneLimit */ ]
  },
  "totals": { "TODO": 45, "IN_PROGRESS": 60, "REVIEW": 25, "DONE": 20 },
  "columnLimit": 100,
  "doneLimit": 20
}
```

## Best Practices

1. **Always Paginate** - Use pagination for all list endpoints (default: 20 items/page, max 100)
2. **Prefer Search Endpoint** - Use `/search` over multiple individual filters; use `/board` for Kanban views
3. **Handle Null Values** - `assigneeId`, `dueDate`, `description`, `tags` can be null
4. **Validate Dates** - Ensure `dueDate` is in future when creating tasks (the server does not check this); send UTC with `Z`
5. **Follow Workflow** - Only offer the transitions in `allowedActions`; the server does not enforce them
6. **Use Assignee Name** - `assigneeName` field populated automatically, no extra lookup needed
7. **Monitor Overdue** - Regularly check `/overdue` endpoint and alert users
8. **Leverage Tags** - Use tags for custom categorization and filtering
9. **Test Assignment** - Verify employee ID exists before assigning
10. **Implement Retry** - Handle temporary failures with retry logic

## Security & Permissions

- **Authentication** - Required for all endpoints
- **Read / create / update / status change** - Any authenticated employee (`isAuthenticated()`)
- **Assign, statistics, delete** - `SUPER_ADMIN`, `ADMIN`, `STORE_MANAGER` only (`@PreAuthorize`); others get 403
- **Visibility** - Employees without an `ASSIGNMENT` or `DEPARTMENT` data scope can read all tasks. An employee with an `ASSIGNMENT` scope (any `INCLUDE` entry, conventionally `OWN`) only sees tasks assigned to them; a `DEPARTMENT` scope limits tasks to assignees in the listed departments (both apply together when both are set). List, search, by employee / status / priority, overdue, board, statistics and by-id are limited accordingly, and update / delete / status change / assign of tasks outside the scope is denied with `403 DATA_SCOPE_DENIED`. Tasks have no vehicle, so `LOCATION` scope does not apply. `SUPER_ADMIN` and internal calls (schedulers) are never restricted. Tasks are not an ACL resource type, so there is no per-record exception
- **Status transitions** - Assignee/manager rules are advertised via `allowedActions` only (not enforced server-side — known gap)

## Performance Optimization

- All list endpoints paginated by default (max page size 100)
- Database indexes on: status, priority, assignee_id, due_date, created_at
- Use `/board` instead of four `/status/{status}` calls for Kanban views
- Statistics are computed on each request (not cached)
- Date range searches optimized with indexes

## Testing Example

```java
@Test
public void testTaskCreationAndAssignment() {
    // Create task
    TaskRequest request = TaskRequest.builder()
        .title("Test Task")
        .status(TaskStatus.TODO)
        .priority(TaskPriority.HIGH)
        .build();
    
    TaskResponse task = taskService.createTask(request);
    assertNotNull(task.getId());
    assertEquals(TaskStatus.TODO, task.getStatus());
    
    // Assign task
    taskService.assignTask(task.getId(), employeeId);
    
    TaskResponse updated = taskService.getTaskById(task.getId());
    assertEquals(employeeId, updated.getAssigneeId());
    assertNotNull(updated.getAssigneeName());
}

@Test
public void testSearchTasks() {
    // Search by status and priority
    PageResponse<TaskResponse> results = taskService.searchTasks(
        null, null, TaskStatus.IN_PROGRESS, TaskPriority.HIGH,
        null, null, 0, 20
    );
    
    assertFalse(results.getContent().isEmpty());
    results.getContent().forEach(task -> {
        assertEquals(TaskStatus.IN_PROGRESS, task.getStatus());
        assertEquals(TaskPriority.HIGH, task.getPriority());
    });
}

@Test
public void testOverdueTasks() {
    // Create overdue task
    TaskRequest request = TaskRequest.builder()
        .title("Overdue Task")
        .dueDate(LocalDateTime.now().minusDays(1))
        .status(TaskStatus.TODO)
        .priority(TaskPriority.HIGH)
        .build();
    
    taskService.createTask(request);
    
    // Fetch overdue tasks
    PageResponse<TaskResponse> overdue = taskService.getOverdueTasks(0, 20);
    assertTrue(overdue.getTotalElements() > 0);
}
```

## API Documentation

Swagger UI: `http://localhost:8080/swagger-ui.html` (OpenAPI JSON: `http://localhost:8080/api-docs`)

## Related Features

- **Employee Management** - Task assignment requires valid employee IDs
- **Notifications** - Task assignments and status changes may trigger notifications
- **Dashboard** - Task statistics appear on role-based dashboards
- **RBAC** - Task management permissions controlled by roles

## Additional Resources
- API Documentation: http://localhost:8080/swagger-ui.html
- Enum labels for task status/priority: `GET /api/v1/meta/enums`
