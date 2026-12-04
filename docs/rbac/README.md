# Role-Based Access Control (RBAC)

## Overview

Comprehensive RBAC system with hierarchical roles, fine-grained permissions, data scopes, and resource-level ACLs.

Endpoint access is enforced by Spring Security: URL rules in `SecurityConfig` plus `@PreAuthorize` role checks on every controller method. Permissions, data scopes and ACLs are managed through the `/api/v1/rbac/**` endpoints and evaluated by `AuthorizationService` / `AuthorizationHelperService` for programmatic checks. All RBAC endpoints return the standard `ApiResponse` envelope (`{ success, message, data, timestamp }`).

## Core Components

1. **Roles** - User roles in the system (SUPER_ADMIN, ADMIN, SALES, INSPECTOR, FINANCE, STORE_MANAGER)
2. **Permissions** - Fine-grained access controls (`resource:action` format)
3. **Custom Employee Permissions** - Direct permission assignment to individual employees
4. **Data Scopes** - Filter data by location, department, or assignment
5. **Resource ACLs** - Individual resource-level access control

## Authorization Precedence

![RBAC authorization precedence: SUPER_ADMIN bypass, resource ACL, role + custom permissions, data scope](../images/rbac-authorization.png)

```
SUPER_ADMIN bypass > Resource ACL > Role + Custom Employee Permissions > Data Scope > Deny
```

**Explanation:**
- **SUPER_ADMIN** (highest): Always allowed
- **Resource ACL**: Explicit grant for a specific resource (e.g. one car), regardless of role permissions
- **Role + Custom Employee Permissions**: Effective permissions = permissions of the employee's roles plus custom permissions granted directly by a super admin
- **Data Scope**: Restricts which records (location, department, assignment) the employee can see
- **Deny**: Otherwise

> **Current enforcement:** HTTP endpoints are guarded by role checks (`SecurityConfig` URL rules + `@PreAuthorize`, see [Endpoint Role Matrix](#endpoint-role-matrix-business-modules)). The ACL and data-scope steps are implemented in `AuthorizationService` / `AuthorizationHelperService` for programmatic checks and are exposed to the frontend via the session's `permissions` and `dataScopes`, but business controllers and list queries do not call them yet.

## Built-in Roles & Permissions

Seeded by `V5__Seed_RBAC_Data.sql`:

| Role | ID | Permissions | Use Case |
|------|-------|------------|----------|
| **SUPER_ADMIN** | 1 | All permissions (incl. `settings:manage`, `acl:manage`, `audit:read`) | Full system access |
| **ADMIN** | 2 | `cars:*`, `car_models:read/write`, `inspections:read/write`, `clients:read/write`, `inquiries:*`, `reservations:*`, `sales:*`, `transactions:read/write`, `storage:*`, `employees:read/write/manage`, `tasks:*`, `events:*`, `reports:view/export`, `settings:read`, `acl:read` | Administrative access |
| **SALES** | 3 | `cars:read`, `clients:read/write`, `inquiries:read/write`, `reservations:read/write/convert`, `sales:read/write`, `tasks:read/write`, `events:read/write`, `reports:view` | Sales operations |
| **INSPECTOR** | 4 | `cars:read`, `inspections:read/write`, `tasks:read/write`, `events:read` | Vehicle inspections |
| **FINANCE** | 5 | `cars:read`, `sales:read`, `transactions:read/write`, `reports:view/export`, `events:read` | Financial operations |
| **STORE_MANAGER** | 6 | `cars:read/write`, `storage:read/write/manage`, `tasks:read/write`, `events:read/write`, `reports:view` | Location management |

(`x:*` above is shorthand for every seeded action of that resource; permissions are stored individually, there is no wildcard permission.)

### Default Credentials

Seeded by `V2__Seed_Data.sql`, `V7__Assign_Employee_Roles.sql` and `V8__Fix_Employee_Roles_And_Add_SuperAdmin.sql`. All use the password `admin123` (change in production):

| Email | Role |
|-------|------|
| `superadmin@wheelshift.com` | SUPER_ADMIN |
| `admin@wheelshift.com` | ADMIN |
| `sales.manager@wheelshift.com` | SALES |
| `inspector@wheelshift.com` | INSPECTOR |
| `finance@wheelshift.com` | FINANCE |
| `store@wheelshift.com` | STORE_MANAGER |

## Quick Start

### 1. Login & Get Token

```bash
POST /api/v1/auth/login
Content-Type: application/json

{
  "email": "admin@wheelshift.com",
  "password": "admin123"
}

Response:
{
  "success": true,
  "message": "Login successful",
  "data": {
    "employeeId": 1,
    "email": "admin@wheelshift.com",
    "name": "Admin User",
    "position": "System Administrator",
    "status": "ACTIVE",
    "roles": ["ADMIN"],
    "permissions": ["cars:read", "cars:write", ...],
    "dataScopes": [],
    "tokenExpiresAt": "2026-12-05T10:15:30Z",
    "accessToken": "eyJhbGc...",
    "tokenType": "Bearer",
    "message": "Login successful"
  },
  "timestamp": "2026-12-04T10:15:30Z"
}
```

`permissions` are the effective permissions (role + custom). See [Authentication](../auth/README.md) for error codes.

### 2. Check Permissions in Code

```java
@Autowired
private AuthorizationHelperService authHelper;

// Basic permission check (role + custom permissions; SUPER_ADMIN always true)
boolean canEdit = authHelper.hasPermission(employeeId, "cars:write");

// Resource-level access check (SUPER_ADMIN or explicit ACL)
boolean canAccessCar = authHelper.canAccessResource(
    employeeId, 
    ResourceType.CAR, 
    123L, 
    AccessLevel.WRITE
);

// Data scopes
Set<String> allowedLocations = authHelper.getLocationScopes(employeeId);
boolean inScope = authHelper.hasLocationAccess(employeeId, "3");
```

For the authenticated employee of the current request use `security/CurrentEmployee`:

```java
Long me = CurrentEmployee.requireId();          // 401 SESSION_EXPIRED if anonymous
boolean admin = CurrentEmployee.isAdmin();      // SUPER_ADMIN or ADMIN
CurrentEmployee.assertSelfOrAdmin(true, employeeId); // 403 unless self or admin
```

### 3. Protect Endpoints

Controllers use role-based `@PreAuthorize` expressions:

```java
@RestController
@RequestMapping("/api/v1/sales")
public class SaleController {

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','SALES','FINANCE')")
    public ResponseEntity<ApiResponse<SaleResponse>> getSale(@PathVariable Long id) {
        // Method implementation
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteSale(@PathVariable Long id) {
        // Method implementation
    }
}
```

## Permissions

Format: `resource:action`, e.g. `cars:read`, `inquiries:assign`.

### Available Resources

- `cars`, `car_models`, `clients`, `employees`, `inquiries`, `reservations`
- `sales`, `transactions`, `inspections`, `storage`, `tasks`, `events`
- `reports`, `settings`, `acl`, `audit`

### Available Actions

- `read` - View operations
- `write` - Create/update operations
- `delete` - Delete operations
- `manage` - Full management (`cars`, `storage`, `employees`, `settings`, `acl`)
- `assign` - Assign to employees (`inquiries`, `tasks`)
- `convert` - Convert reservations to sales
- `view` / `export` - Reports

## Data Scopes

Filter data access based on organizational boundaries:

### Scope Types

1. **LOCATION** - Access limited to specific storage locations
2. **DEPARTMENT** - Access limited to department resources
3. **ASSIGNMENT** - Access only to assigned resources

### Scope Effects

- **INCLUDE** - Grant access to specified scope
- **EXCLUDE** - Deny access to specified scope

### Example

```bash
POST /api/v1/rbac/employees/5/scopes
{
  "scopeType": "LOCATION",
  "scopeValue": "3",
  "effect": "INCLUDE",
  "description": "Main showroom only"
}
```

Employee 5 can only see resources in storage location 3. An employee without scopes of a type is not restricted by that type. The employee's scopes are also returned in the login / `GET /auth/me` session (`dataScopes`).

## Custom Employee Permissions

Assign permissions **directly to individual employees**, independent of their roles.

### Use Case

**Example:** A SALES employee needs temporary access to export reports (normally only ADMIN and FINANCE have this).

**Solution:** Super admin assigns `reports:export` directly to the employee:

```bash
POST /api/v1/rbac/employee-permissions/employees/5
{
  "permissionId": 43,
  "reason": "Temporary access for Q4 sales campaign"
}
```

Only SUPER_ADMIN may assign or remove custom permissions; SUPER_ADMIN and ADMIN may read them.

### How It Works

```
Employee's Final Permissions = Role Permissions + Custom Permissions
```

The system automatically merges both when checking permissions (`PermissionService.hasPermission` / `getEmployeePermissions`) and in the `permissions` array of the login / `/auth/me` session:
- **Role gives:** `["cars:read", "reservations:write"]`
- **Custom adds:** `["cars:write", "transactions:read"]`
- **Total access:** All 4 permissions

### Benefits

✅ **Flexible** - Grant any permission to any employee  
✅ **Temporary** - Easy to add/remove when needed  
✅ **Auditable** - Tracks who granted it and why  
✅ **Independent** - Doesn't affect role definitions  

## Resource ACLs

Override role permissions for specific resources:

### Access Levels

- **READ** - View only
- **WRITE** - View and edit
- **ADMIN** - Full control

### Subject Types

- **EMPLOYEE** - Grant to one employee
- **ROLE** - Grant to everyone with a role

### Resource Types

`CAR`, `CLIENT`, `INQUIRY`, `RESERVATION`, `SALE`, `TRANSACTION`

### Example

```bash
POST /api/v1/rbac/acl/CAR/123
{
  "subjectType": "EMPLOYEE",
  "subjectId": 5,
  "access": "ADMIN",
  "reason": "Handles this consignment"
}
```
Employee 5 has admin access to car 123, regardless of role permissions.

**Check in Code:**
```java
boolean canEdit = authHelper.canAccessResource(
    employeeId, 
    ResourceType.CAR, 
    carId, 
    AccessLevel.WRITE
);
```

## API Endpoints

All endpoints are under `/api/v1`, return `ApiResponse`, and require a JWT. Creates return `201`; updates, assignments and deletes return `200` with `ApiResponse<Void>` (no `204`).

### Authentication
| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/auth/login` | Login and get JWT token + session |
| GET | `/auth/me` | Current session (roles, effective permissions, data scopes) |
| GET | `/auth/validate-session` | Check whether the token is valid |
| PUT | `/auth/me/password` | Change own password |
| PUT | `/auth/me/profile` | Update own name / phone / profile image |
| POST | `/auth/logout` | Logout |

### Roles
| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| GET | `/rbac/roles` | SA, AD | Get all roles |
| GET | `/rbac/roles/{roleId}` | SA, AD | Get role by ID |
| GET | `/rbac/roles/name/{name}` | SA, AD | Get role by name |
| POST | `/rbac/roles` | SA | Create role |
| PUT | `/rbac/roles/{roleId}` | SA | Update role |
| DELETE | `/rbac/roles/{roleId}` | SA | Delete role |
| POST | `/rbac/roles/{roleId}/permissions/{permissionId}` | SA | Add permission to role |
| DELETE | `/rbac/roles/{roleId}/permissions/{permissionId}` | SA | Remove permission from role |

### Employee Roles
| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| GET | `/rbac/employees/{employeeId}/roles` | SA, AD | Get employee roles |
| POST | `/rbac/employees/{employeeId}/roles/{roleId}` | SA, AD | Assign role to employee |
| DELETE | `/rbac/employees/{employeeId}/roles/{roleId}` | SA, AD | Remove role from employee |

### Permissions
| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| GET | `/rbac/permissions` | SA, AD | Get all permissions |
| GET | `/rbac/permissions/{permissionId}` | SA, AD | Get permission by ID |
| GET | `/rbac/permissions/name/{name}` | SA, AD | Get permission by name |
| GET | `/rbac/permissions/role/{roleId}` | SA, AD | Permissions of a role |
| GET | `/rbac/permissions/employee/{employeeId}` | SA, AD | Permissions of an employee |
| POST | `/rbac/permissions` | SA | Create permission |
| PUT | `/rbac/permissions/{permissionId}` | SA | Update permission |
| DELETE | `/rbac/permissions/{permissionId}` | SA | Delete permission |

### Data Scopes
| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| GET | `/rbac/employees/{employeeId}/scopes` | SA, AD | Get employee scopes |
| POST | `/rbac/employees/{employeeId}/scopes` | SA, AD | Create data scope |
| GET | `/rbac/employees/scopes/{scopeId}` | SA, AD | Get data scope |
| PUT | `/rbac/employees/scopes/{scopeId}` | SA, AD | Update data scope |
| DELETE | `/rbac/employees/scopes/{scopeId}` | SA, AD | Delete data scope |

### Resource ACLs
| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| GET | `/rbac/acl/{resourceType}/{resourceId}` | SA, AD | Get resource ACLs |
| POST | `/rbac/acl/{resourceType}/{resourceId}` | SA, AD | Grant resource access |
| DELETE | `/rbac/acl/{aclId}` | SA, AD | Revoke one ACL entry |
| DELETE | `/rbac/acl/{resourceType}/{resourceId}` | SA | Revoke all ACL entries of a resource |

### Custom Employee Permissions
| Method | Endpoint | Access | Description |
|--------|----------|--------|-------------|
| POST | `/rbac/employee-permissions/employees/{employeeId}` | SA | Assign custom permission to employee |
| DELETE | `/rbac/employee-permissions/employees/{employeeId}/permissions/{permissionId}` | SA | Remove custom permission |
| DELETE | `/rbac/employee-permissions/employees/{employeeId}` | SA | Remove all custom permissions |
| GET | `/rbac/employee-permissions/employees/{employeeId}` | SA, AD | Get employee's custom permissions |
| GET | `/rbac/employee-permissions/employees/{employeeId}/permission-names` | SA, AD | Get custom permission names |
| GET | `/rbac/employee-permissions/{id}` | SA, AD | Get custom permission entry |

SA = SUPER_ADMIN, AD = ADMIN.

## Endpoint Role Matrix (business modules)

Method security on the main business controllers (SA=SUPER_ADMIN, AD=ADMIN, SL=SALES, IN=INSPECTOR, FI=FINANCE, SM=STORE_MANAGER):

| Module | Rule |
|--------|------|
| Inquiries | create/update/status/convert SA, AD, SL; reads SA, AD, SL, SM; delete SA, AD; assign SA, AD, SL |
| Reservations | create/update/cancel/convert-to-sale SA, AD, SL; deposit-status SA, AD, SL, FI; reads SA, AD, SL, FI |
| Sales | create SA, AD, SL; update SA, AD; delete SA; reads SA, AD, SL, FI; revenue/commission totals SA, AD, FI |
| Financial transactions | create SA, AD, FI; update SA, FI; delete SA; reads SA, AD, FI |
| Tasks | read/create/update/status any authenticated; assign + statistics SA, AD, SM; delete SA, AD, SM |
| Events | create/update/delete SA, AD, SM, SL; reads any authenticated |
| Notification preferences | any authenticated, owner-or-admin (`/notifications/preferences/me` for self) |
| Notification templates | reads/writes SA, AD; delete SA |

Task status transitions are advertised via `allowedActions` but not enforced server-side.

## Database Schema

### Tables

- `roles` - Role definitions
- `permissions` - Permission definitions
- `role_permissions` - Role-permission mappings
- `employee_roles` - Employee-role assignments
- `employee_permissions` - Custom employee permissions (with `granted_by`, `reason`)
- `employee_data_scopes` - Employee data scope filters
- `resource_acl` - Resource-level access control

### Migrations

- `V4__Add_RBAC_Tables.sql` - Creates RBAC tables
- `V5__Seed_RBAC_Data.sql` - Seeds default roles and permissions
- `V7__Assign_Employee_Roles.sql`, `V8__Fix_Employee_Roles_And_Add_SuperAdmin.sql` - Seed role assignments and the super admin
- `V11__Add_Employee_Custom_Permissions.sql` - Creates `employee_permissions`

## Best Practices

1. **Use Resource ACLs Sparingly** - Reserve for exceptional cases
2. **Prefer Role Permissions** - Use roles for common access patterns
3. **Document Custom Roles** - When creating custom roles, document their purpose
4. **Regular Audits** - Review permissions and ACLs periodically
5. **Least Privilege** - Grant minimum necessary permissions
6. **Test Authorization** - Verify permissions in integration tests
7. **Avoid Permission Conflicts** - Don't mix INCLUDE/EXCLUDE for the same scope

## Common Scenarios

### Scenario 1: Sales Person with Assignment Scope
```
Role: SALES
Permissions: inquiries:read/write, reservations:read/write/convert, sales:read/write, clients:read/write
Data Scope: ASSIGNMENT (only assigned inquiries)
Result: Can manage own inquiries and reservations
```

### Scenario 2: Store Manager with Location Scope
```
Role: STORE_MANAGER
Permissions: cars:read/write, storage:read/write/manage, tasks:read/write
Data Scope: LOCATION (3)
Result: Car and storage management for their store only
```

### Scenario 3: Finance Officer with Department Scope
```
Role: FINANCE
Permissions: transactions:read/write, sales:read, reports:view/export
Data Scope: DEPARTMENT (Finance)
Result: All financial operations, read-only sales
```

### Scenario 4: Temporary Special Access
```
Scenario: Employee needs temporary access to a specific car
Solution: Create Resource ACL (POST /api/v1/rbac/acl/CAR/123)
Subject: EMPLOYEE 5
Access Level: WRITE
Duration: Remove the ACL entry when no longer needed
```

## Implementation Files

### Enums (6)
- `RoleType`, `ScopeType`, `ScopeEffect`, `ResourceType`, `SubjectType`, `AccessLevel`

### Entities (5)
- `Role`, `Permission`, `EmployeePermission`, `EmployeeDataScope`, `ResourceACL`

### Services (7)
- `RoleService`, `PermissionService`, `EmployeePermissionService`, `DataScopeService`, `ResourceACLService`, `AuthorizationService`, `AuthorizationHelperService`

### Controllers (7)
- `AuthController`, `RoleController`, `PermissionController`, `EmployeeRoleController`, `EmployeePermissionController`, `DataScopeController`, `ResourceACLController`

### Security
- `EmployeeUserDetails`, `EmployeeUserDetailsService`, `JwtAuthenticationFilter`, `JwtTokenProvider`, `CurrentEmployee`, `CustomAuthenticationEntryPoint`, `CustomAccessDeniedHandler`

---

## 📚 Documentation

### Complete Guides
- **[RBAC Complete Beginner's Guide](./RBAC_COMPLETE_GUIDE.md)** - Comprehensive guide with diagrams
- **[Helper Methods Guide](./RBAC_HELPER_METHODS.md)** - Authorization helper methods documentation
- **[Authentication](../auth/README.md)** - Login, session and error codes

### Technical Documentation
- **[Implementation Summary](./RBAC_IMPLEMENTATION_SUMMARY.md)** - Detailed implementation overview
- **[Usage Guide](./RBAC_USAGE_GUIDE.md)** - How to use the RBAC system

---

## Troubleshooting

### Access Denied (403)

1. Check employee has required role: `GET /api/v1/rbac/employees/{id}/roles`
2. Verify role has permission: `GET /api/v1/rbac/permissions/role/{roleId}`
3. Check data scopes: `GET /api/v1/rbac/employees/{id}/scopes`
4. Review resource ACLs: `GET /api/v1/rbac/acl/{resourceType}/{resourceId}`
5. Verify JWT token is valid and not expired (`GET /api/v1/auth/validate-session`)

### Permission Not Working
1. Confirm permission exists: `GET /api/v1/rbac/permissions`
2. Check role-permission mapping in database
3. Ensure employee-role assignment is active
4. Re-login: role changes are read when the token is used, but the frontend's cached session (`permissions`) must be refreshed via `GET /auth/me`
5. Check `@PreAuthorize` annotation syntax

### Data Scope Issues
1. Verify scope type and value are correct
2. Check effect (INCLUDE vs EXCLUDE)
3. Ensure resource entity has the scope field (location, department)
4. An employee with no scopes of a type is unrestricted for that type

## API Documentation

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/api-docs`

### Enums
- `RoleType`: `SUPER_ADMIN`, `ADMIN`, `SALES`, `INSPECTOR`, `FINANCE`, `STORE_MANAGER`
- `ScopeType`: `LOCATION`, `DEPARTMENT`, `ASSIGNMENT`
- `ScopeEffect`: `INCLUDE`, `EXCLUDE`
- `ResourceType`: `CAR`, `CLIENT`, `INQUIRY`, `RESERVATION`, `SALE`, `TRANSACTION`
- `SubjectType`: `ROLE`, `EMPLOYEE`
- `AccessLevel`: `READ`, `WRITE`, `ADMIN`

## Security Configuration

```java
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true, securedEnabled = true)
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/files/public/**").permitAll()
                .requestMatchers("/api/v1/rbac/roles/**", "/api/v1/rbac/permissions/**",
                                 "/api/v1/rbac/employees/*/scopes/**", "/api/v1/rbac/acl/**")
                    .hasAnyRole("SUPER_ADMIN", "ADMIN")
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthenticationFilter,
                UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
```

**Features:**
- JWT token authentication (HS256, 24 h, no refresh token)
- BCrypt password encoding
- Stateless session management
- Method-level security with `@PreAuthorize` (finer rules, e.g. SUPER_ADMIN-only writes, are on the controller methods)
- One-time ticket authentication for the notification SSE stream (`/api/v1/notifications/stream/me?ticket=...`)

## Testing Examples

```java
@Test
public void testRolePermission() {
    // Employee with SALES role
    boolean hasAccess = authHelper.hasPermission(salesEmployeeId, "inquiries:write");
    assertTrue(hasAccess);
}

@Test
public void testCustomPermission() {
    // Grant reports:export directly to a SALES employee
    employeePermissionService.assignPermissionToEmployee(
        salesEmployeeId,
        new EmployeePermissionRequest(reportsExportPermissionId, "Q4 campaign"),
        superAdminId);

    assertTrue(permissionService.getEmployeePermissions(salesEmployeeId).contains("reports:export"));
}

@Test
public void testResourceACL() {
    // Grant employee access to car 123
    ResourceACLRequest request = new ResourceACLRequest();
    request.setSubjectType(SubjectType.EMPLOYEE);
    request.setSubjectId(employeeId);
    request.setAccess(AccessLevel.WRITE);
    aclService.addACL(ResourceType.CAR, 123L, request, superAdminId);

    // Check access
    boolean canEdit = authHelper.canAccessResource(
        employeeId, ResourceType.CAR, 123L, AccessLevel.WRITE
    );

    assertTrue(canEdit);
}
```

## Additional Resources
- API Documentation: http://localhost:8080/swagger-ui.html
