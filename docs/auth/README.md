# Authentication System Documentation

## Overview

WheelShiftPro uses a JWT (JSON Web Token) based authentication system with Spring Security, implementing Role-Based Access Control (RBAC) for authorization. This system provides secure user authentication, stateless token management, and granular permission control.

All authentication endpoints return the standard `ApiResponse` envelope (`{ success, message, data, timestamp }`); the payload is in `data`. Errors are returned as `ErrorResponse` (not enveloped). All timestamps are UTC ISO-8601 with a `Z` suffix.

## System Architecture

### Request Pipeline

Every request passes through the same filter chain before reaching a controller. Errors raised at any stage are mapped to `ErrorResponse` by `CustomAuthenticationEntryPoint` (401), `CustomAccessDeniedHandler` (403) or `GlobalExceptionHandler`.

![Request pipeline: Correlation, Sort, JWT/ticket filter, @PreAuthorize, controller, GlobalExceptionHandler](../images/request-pipeline.png)

### Authentication Flow

```mermaid
sequenceDiagram
    participant Client
    participant AuthController
    participant AuthService
    participant AuthenticationManager
    participant JwtTokenProvider
    participant JwtAuthenticationFilter

    Client->>AuthController: POST /api/v1/auth/login
    AuthController->>AuthService: login(request, clientIp)
    AuthService->>AuthService: rate limit check (429 TOO_MANY_LOGIN_ATTEMPTS)
    AuthService->>AuthenticationManager: authenticate(email, password)
    AuthenticationManager-->>AuthService: Authentication (or 401 / 403 ACCOUNT_INACTIVE)
    AuthService->>JwtTokenProvider: generateToken(authentication)
    JwtTokenProvider-->>AuthService: JWT Token
    AuthService-->>AuthController: AuthResponse (session + token)
    AuthController-->>Client: ApiResponse<AuthResponse>

    Client->>JwtAuthenticationFilter: Request with Authorization header
    JwtAuthenticationFilter->>JwtTokenProvider: validateToken(token)
    JwtTokenProvider-->>JwtAuthenticationFilter: Token valid
    JwtAuthenticationFilter->>JwtAuthenticationFilter: reload employee: ACTIVE? token version current?
    JwtAuthenticationFilter-->>Client: Protected resource (after @PreAuthorize)
```

### Key Components

1. **AuthController** - Handles authentication endpoints (thin; delegates to `AuthService`)
2. **AuthService / AuthServiceImpl** - Login, session building, self-service password and profile updates
3. **SecurityConfig** - Spring Security configuration with JWT (stateless, method security enabled)
4. **JwtTokenProvider** - JWT token generation and validation
5. **JwtAuthenticationFilter** - Request interceptor for JWT validation (plus SSE ticket authentication, see below)
6. **EmployeeUserDetailsService** - User data access
7. **CurrentEmployee** (`security/CurrentEmployee`) - Static helpers for the authenticated employee: `get()`, `require()`, `requireId()`, `hasAuthority(code)`, `assertSelfOr(permission, ...)`
8. **CustomAuthenticationEntryPoint / CustomAccessDeniedHandler** - JSON 401 / 403 responses from the filter chain
9. **RBAC System** - Permission catalog and role matrix in code, custom grants, data scopes, ACLs ([RBAC](../rbac/README.md))

### SSE Ticket Authentication

A browser's native `EventSource` cannot send an `Authorization` header. For the notification stream only, `JwtAuthenticationFilter` also accepts a one-time ticket:

1. `POST /api/v1/notifications/stream-ticket` (with JWT) returns `{ ticket, expiresAt }` (single use, valid 60 s).
2. Open `GET /api/v1/notifications/stream/me?ticket=<ticket>`.

The ticket is accepted **only** on `GET /api/v1/notifications/stream/me` and only when no `Authorization` header is present. Unlike JWT authentication, ticket redemption rejects inactive employees.

## Authentication Endpoints

`/api/v1/auth/**` is `permitAll` in `SecurityConfig`; the `/me*` endpoints check the principal themselves and return `401 SESSION_EXPIRED` when called without a valid token (this is the `/auth/me*` code only; every other protected endpoint answers `TOKEN_EXPIRED` / `INVALID_TOKEN` / `AUTHENTICATION_REQUIRED`, see [Error Handling](#error-handling)).

### Login

![Login flow: 401 generic failure, 403 ACCOUNT_INACTIVE, session on success](../images/login-flow.png)

- **URL**: `POST /api/v1/auth/login`
- **Body**: 
  ```json
  {
    "email": "user@example.com",
    "password": "password"
  }
  ```
  Add `"rememberMe": true` (mobile app) to also get `refreshToken` and `refreshTokenExpiresAt`; see [Refresh the Session](#refresh-the-session-mobile-app).
- **Success Response** (`200`):
  ```json
  {
    "success": true,
    "message": "Login successful",
    "data": {
      "employeeId": 1,
      "email": "user@example.com",
      "name": "John Doe",
      "position": "System Administrator",
      "status": "ACTIVE",
      "roles": ["ADMIN"],
      "permissions": ["audit-logs:read", "cars:read", "cars:write", "inquiries:read"],
      "dataScopes": [
        {
          "id": 1,
          "employeeId": 1,
          "scopeType": "LOCATION",
          "scopeValue": "3",
          "effect": "INCLUDE",
          "description": null,
          "createdAt": "2026-12-01T09:00:00Z",
          "updatedAt": "2026-12-01T09:00:00Z"
        }
      ],
      "tokenExpiresAt": "2026-12-05T10:15:30Z",
      "message": "Login successful",
      "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
      "tokenType": "Bearer"
    },
    "timestamp": "2026-12-04T10:15:30Z"
  }
  ```
  - `permissions` are the **effective** permissions — the permissions of the employee's roles (fixed matrix, see [RBAC §4](../rbac/README.md#4-roles-the-permission-catalog-and-the-matrix)) plus their custom grants — sorted. These are exactly the authorities endpoints check with `hasAuthority(...)`; gate the UI on them.
  - `dataScopes` restrict which records the employee can see; `tokenExpiresAt` is the JWT expiry (UTC).
- **Error Responses**:
  - `401 AUTHENTICATION_FAILED` - "Invalid email or password." Returned for both an unknown email and a wrong password, so account existence cannot be probed.
  - `403 ACCOUNT_INACTIVE` - Credentials are correct but the account status is `INACTIVE` or `SUSPENDED` (with a wrong password an inactive account also gets the generic 401).
  - `422` - Validation error (missing/invalid email, missing password).
  - `429 TOO_MANY_LOGIN_ATTEMPTS` - Too many attempts from the client's IP address, or too many failed attempts for the email. The `Retry-After` header gives the seconds to wait. See [Login rate limiting](#login-rate-limiting).

### Get Current User
- **URL**: `GET /api/v1/auth/me`
- **Headers**: 
  ```
  Authorization: Bearer <jwt_token>
  ```
- **Success Response**: same session payload as login (`employeeId`, `email`, `name`, `position`, `status`, `roles`, `permissions`, `dataScopes`, `tokenExpiresAt`), without `accessToken`/`tokenType`:
  ```json
  {
    "success": true,
    "message": "Success",
    "data": {
      "employeeId": 1,
      "email": "user@example.com",
      "name": "John Doe",
      "position": "System Administrator",
      "status": "ACTIVE",
      "roles": ["ADMIN"],
      "permissions": ["cars:read", "cars:write"],
      "dataScopes": [],
      "tokenExpiresAt": "2026-12-05T10:15:30Z"
    },
    "timestamp": "2026-12-04T10:20:00Z"
  }
  ```
- **Error Responses**: `401 SESSION_EXPIRED` when no valid token is sent.

### Change My Password
- **URL**: `PUT /api/v1/auth/me/password`
- **Body**:
  ```json
  {
    "currentPassword": "old-password",
    "newPassword": "new-password-8-to-128-chars",
    "rememberMe": true
  }
  ```
  `rememberMe` is optional; the mobile app sends `true` to get a new refresh token, because the change ends every earlier one.
- **Success Response**: `200` `ApiResponse<AuthResponse>` with message `"Password changed successfully"`: the refreshed session **with a new `accessToken`**. Replace the stored token with it.
- **Error Responses**:
  - `409 INVALID_CURRENT_PASSWORD` - Current password is incorrect
  - `409 PASSWORD_UNCHANGED` - New password equals the current password
  - `422` - `newPassword` shorter than 8 or longer than 128 characters
  - `401 SESSION_EXPIRED` - Not authenticated
- The change is written to the audit log with level `CRITICAL`.
- **Every token issued before the change is revoked**, on every device, including the one used for this call: those requests now get `401 TOKEN_REVOKED`. See [Token revocation](#token-revocation).

### Update My Profile
- **URL**: `PUT /api/v1/auth/me/profile`
- **Body**:
  ```json
  {
    "name": "John Doe",
    "phone": "+91-98450-10001",
    "profileImageId": "file-id-of-uploaded-image"
  }
  ```
  `name` is required (max 128); `phone` (max 32) and `profileImageId` (max 64) are optional and blank/null clears them.
- **Success Response**: `200` `ApiResponse<AuthResponse>` with the refreshed session (message `"Profile updated successfully"`).
- Email, position, department, roles and status can only be changed by administrators through the employee endpoints.

### Token Validation
- **URL**: `GET /api/v1/auth/validate-session`
- **Headers**: 
  ```
  Authorization: Bearer <jwt_token>
  ```
- **Success Response**:
  ```json
  {
    "success": true,
    "message": "Success",
    "data": {
      "valid": true,
      "expired": false,
      "message": "Token is valid",
      "errorCode": null,
      "employeeId": 1,
      "email": "user@example.com"
    },
    "timestamp": "2026-12-04T10:20:00Z"
  }
  ```
- **Expired Token Response** (still HTTP `200`; check `data.valid`):
  ```json
  {
    "success": true,
    "message": "Success",
    "data": {
      "valid": false,
      "expired": true,
      "message": "Token expired or invalid",
      "errorCode": "TOKEN_EXPIRED",
      "employeeId": null,
      "email": null
    },
    "timestamp": "2026-12-04T10:20:00Z"
  }
  ```

### Refresh the Session (mobile app)
- **URL**: `POST /api/v1/auth/refresh` (public: the refresh token is the credential)
- **Body**: `{ "refreshToken": "..." }`
- **Success Response**: `200` `ApiResponse<AuthResponse>`: the whole session as after login, with a new `accessToken`, a new `refreshToken` and `refreshTokenExpiresAt`. Store the new refresh token before using the session; the old one is used up.
- **Error Responses**: `401 SESSION_EXPIRED` when the token is unknown, expired, already used, revoked, or the account is no longer active: show the login screen. `422 VALIDATION_ERROR` when it is missing.

### Logout
- **URL**: `POST /api/v1/auth/logout`
- **Body** (optional, mobile app): `{ "refreshToken": "...", "pushToken": "..." }`. Ends this device's session on the server and stops push notifications to this phone.
- **Headers**: 
  ```
  Authorization: Bearer <jwt_token>
  ```
- **Success Response**:
  ```json
  {
    "success": true,
    "message": "Logout successful. Please discard the JWT token on client side.",
    "data": null,
    "timestamp": "2026-12-04T10:30:00Z"
  }
  ```
- Signs out this device only (the client discards its token). Other sessions stay signed in; use `POST /auth/logout-all` to end them.

### Log Out of All Sessions
- **URL**: `POST /api/v1/auth/logout-all`
- **Headers**: `Authorization: Bearer <jwt_token>`
- **Success Response**: `200` `ApiResponse<Void>` with message `"Signed out of all sessions"`.
- Revokes every access and refresh token of the employee, and stops push notifications to their phones until they sign in there again, on every device, including the one used for this call (`401 TOKEN_REVOKED` afterwards). Log in again to continue. Audited as `LOGOUT_ALL_SESSIONS` (`HIGH`).
- **Error Responses**: `401 SESSION_EXPIRED` - Not authenticated

## Token Management

### JWT Configuration

The system uses JWT tokens with the following configuration:

- **Token Expiration**: 24 hours (86400000 ms) - configurable via `jwt.expiration` (env `JWT_EXPIRATION_MS`)
- **Algorithm**: HS256 (HMAC with SHA-256)
- **Token Format**: Bearer token in Authorization header
- **Refresh Tokens**: for the mobile app, on request (`rememberMe: true` at login). Valid 30 days (`auth.refresh-token.ttl-days`, env `REFRESH_TOKEN_TTL_DAYS`), renewed on every use, usable once. Only the SHA-256 hash is stored (`refresh_tokens`). Reusing a token more than 30 s after it was replaced (`auth.refresh-token.reuse-grace-seconds`) ends the session of that device, as the token may have been stolen. The web app does not ask for one and re-authenticates after expiry
- **Claims**:
  - `sub`: Employee ID
  - `email`: Employee email address
  - `ver`: The employee's token version when the token was issued (see [Token revocation](#token-revocation))
  - `iat`: Issued at timestamp
  - `exp`: Expiration timestamp

### Token Lifecycle

1. **Generation**: Token created upon successful login
2. **Validation**: Automatic validation on each protected request via `JwtAuthenticationFilter`
3. **Usage**: Include in Authorization header: `Bearer <token>`
4. **Expiration**: Token expires after 24 hours (configurable); `tokenExpiresAt` in the session tells the client when
5. **Renewal**: Client must re-authenticate after expiration
6. **Logout**: Client discards token. `POST /auth/logout-all` revokes every token server-side

### Token revocation

`JwtAuthenticationFilter` reloads the employee on every request and refuses a correctly signed, unexpired token when:

| Situation | 401 `code` |
|-----------|------------|
| The account is `INACTIVE` or `SUSPENDED` | `ACCOUNT_DISABLED` |
| The token's `ver` claim is older than the employee's `token_version` | `TOKEN_REVOKED` |
| The employee no longer exists | `INVALID_TOKEN` |

`employees.token_version` (migration V28) is incremented, which revokes every token issued before, when:

- the employee changes their password (`PUT /auth/me/password`, which returns a fresh token);
- an administrator sets a new password for the employee (`PUT /employees/{id}`);
- the account goes from `ACTIVE` to `INACTIVE` or `SUSPENDED` (`PUT /employees/{id}/status` or `PUT /employees/{id}`), so old tokens stay dead if the account is reactivated later;
- the employee calls `POST /auth/logout-all`.

Tokens issued before V28 have no `ver` claim and count as version 0, so they keep working until the first revocation. Role, permission and data-scope changes need no revocation: authorities are rebuilt on every request.

### Login rate limiting

`POST /auth/login` is throttled by `LoginAttemptServiceImpl` with Redis counters shared by every instance:

| Limit | Default | Property |
|-------|---------|----------|
| Attempts per client IP (successful or not) | 20 per 60 s | `auth.login.rate-limit.ip.max-attempts`, `...ip.window-seconds` |
| Failed attempts per email | 5 per 15 min | `auth.login.rate-limit.email.max-failures`, `...email.window-seconds` |

Over a limit the response is `429 TOO_MANY_LOGIN_ATTEMPTS` with a `Retry-After` header; the password is not checked. A successful login resets the email's count. Reaching the email limit writes a `LOGIN_LOCKOUT` audit entry (`HIGH`). A correct password on an inactive account is not counted as a failure. Turn the limiter off with `auth.login.rate-limit.enabled=false`. If Redis is unreachable, logins are not blocked (a warning is logged).

The client IP is `request.getRemoteAddr()`. Behind a load balancer, set `server.forward-headers-strategy` so that it is the real client and not the proxy: the `prod` profile uses `native` (env `FORWARD_HEADERS_STRATEGY`), which trusts `X-Forwarded-For` only from private-network addresses. Otherwise every user shares the proxy's IP limit.

## Error Handling

The system provides distinct error responses for different scenarios:

### Authentication Required (401 Unauthorized)
Returned by `CustomAuthenticationEntryPoint` when a protected endpoint is called without a valid token. `JwtAuthenticationFilter` records why authentication failed and the entry point reports it in `code`:

| Situation | `code` |
|-----------|--------|
| No token sent | `AUTHENTICATION_REQUIRED` |
| Token expired | `TOKEN_EXPIRED` |
| Token malformed, forged or signed with the wrong key, or its employee was deleted | `INVALID_TOKEN` |
| Token revoked (password change, deactivation, logout from all sessions) | `TOKEN_REVOKED` |
| Account is `INACTIVE` or `SUSPENDED` | `ACCOUNT_DISABLED` |

Example (no token):
```json
{
  "type": "about:blank",
  "title": "Authentication Required",
  "status": 401,
  "detail": "You must be logged in to access this resource. Please provide valid authentication credentials.",
  "instance": "/api/v1/rbac/permissions",
  "code": "AUTHENTICATION_REQUIRED",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

For `TOKEN_EXPIRED` the `detail` is "Your session has expired. Please log in again."; for `INVALID_TOKEN` it is "The authentication token is invalid. Please log in again."; for `TOKEN_REVOKED` it is "This session has been ended (password change or sign-out from all devices). Please log in again."; for `ACCOUNT_DISABLED` it is "Your account is inactive or suspended. Please contact your administrator."; `status`, `title` and the rest of the body are unchanged. The frontend should treat all of them as "log in again".

### Authentication Failed (401 Unauthorized)
Returned by `POST /auth/login` for an unknown email or a wrong password:
```json
{
  "type": "about:blank",
  "title": "Authentication Failed",
  "status": 401,
  "detail": "Invalid email or password.",
  "instance": "/api/v1/auth/login",
  "code": "AUTHENTICATION_FAILED",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

### Session Expired (401 Unauthorized)
Returned by `/auth/me`, `/auth/me/password`, `/auth/me/profile` and `/auth/logout-all` when no authenticated employee is present:
```json
{
  "type": "about:blank",
  "title": "Session Expired",
  "status": 401,
  "detail": "Your session has expired. Please login again.",
  "instance": "/api/v1/auth/me",
  "code": "SESSION_EXPIRED",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

### Account Inactive (403 Forbidden)
Returned by login when the password is correct but the account is `INACTIVE` or `SUSPENDED`:
```json
{
  "type": "about:blank",
  "title": "Account Inactive",
  "status": 403,
  "detail": "Your account is suspended. Please contact your administrator.",
  "instance": "/api/v1/auth/login",
  "code": "ACCOUNT_INACTIVE",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

### Too Many Login Attempts (429 Too Many Requests)
Returned by login when a [rate limit](#login-rate-limiting) is reached, with header `Retry-After: <seconds>`:
```json
{
  "type": "about:blank",
  "title": "Too Many Login Attempts",
  "status": 429,
  "detail": "Too many failed login attempts for this account. Please try again later.",
  "instance": "/api/v1/auth/login",
  "code": "TOO_MANY_LOGIN_ATTEMPTS",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

### Insufficient Permissions (403 Forbidden)
```json
{
  "type": "about:blank",
  "title": "Insufficient Permissions",
  "status": 403,
  "detail": "You do not have sufficient permissions to access this resource.",
  "instance": "/api/v1/rbac/permissions",
  "code": "INSUFFICIENT_PERMISSIONS",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

### Access Denied (403 Forbidden)
Returned when a `@PreAuthorize` rule or URL rule rejects an authenticated user:
```json
{
  "type": "about:blank",
  "title": "Access Denied",
  "status": 403,
  "detail": "You are not allowed to access this resource. Please contact your administrator if you believe this is an error.",
  "instance": "/api/v1/rbac/permissions",
  "code": "ACCESS_DENIED",
  "timestamp": "2026-12-04T10:30:00Z"
}
```

## Error Code Reference

| Error Code | HTTP Status | Description | Action Required |
|------------|-------------|-------------|-----------------|
| `AUTHENTICATION_REQUIRED` | 401 | Protected endpoint called with no token | Re-authenticate |
| `TOKEN_EXPIRED` | 401 | Protected endpoint called with an expired token | Re-authenticate |
| `INVALID_TOKEN` | 401 | Protected endpoint called with a malformed, forged or wrong-signature token | Re-authenticate |
| `AUTHENTICATION_FAILED` | 401 | Login failed: unknown email or wrong password (generic message) | Verify credentials |
| `SESSION_EXPIRED` | 401 | `/auth/me*` called without an authenticated employee | Re-authenticate |
| `ACCOUNT_INACTIVE` | 403 | Valid credentials but account is INACTIVE / SUSPENDED | Contact admin |
| `INSUFFICIENT_PERMISSIONS` | 403 | User lacks required permissions | Contact admin for role assignment |
| `ACCESS_DENIED` | 403 | The endpoint's permission is missing (and no record ACL grant applies), or an ownership check failed | Ask an admin for the role or a custom grant |
| `INVALID_CURRENT_PASSWORD` | 409 | Password change: current password is wrong | Re-enter current password |
| `PASSWORD_UNCHANGED` | 409 | Password change: new password equals current | Choose a different password |
| `TOKEN_EXPIRED` (validate-session) | 200 | Also the value of `data.errorCode` in a `validate-session` response with `valid: false` (not an HTTP error there) | Re-authenticate |

## Frontend Integration

All success payloads are wrapped in `ApiResponse`, so with axios the payload is at `response.data.data`. Error bodies (`ErrorResponse`) are not wrapped: the code is at `error.response.data.code`.

### Handling Authentication Errors

```javascript
// Example axios interceptor for handling auth errors
axios.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status;
    const errorCode = error.response?.data?.code;
    const isLogin = error.config?.url?.endsWith('/auth/login');

    if (status === 401 && !isLogin) {
      // errorCode is AUTHENTICATION_REQUIRED, TOKEN_EXPIRED, INVALID_TOKEN or SESSION_EXPIRED
      // (/auth/me*) - in every case clear the session and redirect to login
      sessionStorage.removeItem('jwt_token');
      window.location.href = '/login';
    } else if (status === 401) {
      showError('Invalid email or password');
    } else if (status === 403) {
      if (errorCode === 'ACCOUNT_INACTIVE') {
        showError(error.response.data.detail);
      } else {
        showError('You do not have permission to perform this action');
      }
    }

    return Promise.reject(error);
  }
);

// Add token to all requests
axios.interceptors.request.use(
  (config) => {
    const token = sessionStorage.getItem('jwt_token');
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error) => Promise.reject(error)
);
```

### Token Storage and Management

```javascript
// Store token after login
const login = async (email, password) => {
  try {
    const response = await axios.post('/api/v1/auth/login', { email, password });
    const session = response.data.data; // unwrap ApiResponse
    const { accessToken, employeeId, roles, permissions, dataScopes, tokenExpiresAt } = session;

    // Prefer in-memory state or sessionStorage over localStorage
    sessionStorage.setItem('jwt_token', accessToken);
    sessionStorage.setItem('user', JSON.stringify({ employeeId, roles, permissions, dataScopes, tokenExpiresAt }));

    return session;
  } catch (error) {
    console.error('Login failed:', error);
    throw error;
  }
};

// Logout - remove token
const logout = async () => {
  try {
    await axios.post('/api/v1/auth/logout');
  } finally {
    // Always remove token from storage
    sessionStorage.removeItem('jwt_token');
    sessionStorage.removeItem('user');
    window.location.href = '/login';
  }
};

// Check if user is authenticated (token present and not past tokenExpiresAt)
const isAuthenticated = () => {
  const user = JSON.parse(sessionStorage.getItem('user') || 'null');
  return !!sessionStorage.getItem('jwt_token')
    && (!user?.tokenExpiresAt || new Date(user.tokenExpiresAt) > new Date());
};
```

### Token Validation

```javascript
// Validate token before making sensitive requests
const validateToken = async () => {
  try {
    const response = await axios.get('/api/v1/auth/validate-session');
    return response.data.data.valid; // unwrap ApiResponse
  } catch (error) {
    return false;
  }
};

// Use before critical operations
const performCriticalOperation = async () => {
  const isTokenValid = await validateToken();
  if (!isTokenValid) {
    sessionStorage.removeItem('jwt_token');
    window.location.href = '/login';
    return;
  }

  // Proceed with operation
  await axios.get('/api/v1/rbac/permissions');
};
```

## Security Considerations

### JWT Security

1. **Token Storage**: Prefer in-memory state or sessionStorage; localStorage persists across sessions and is readable by any script on the page
2. **HTTPS Only**: Always use HTTPS in production to prevent token interception
3. **Token Expiration**: Tokens expire after 24 hours by default
4. **Secret Key**: Use a strong secret key (minimum 256 bits) in production
5. **Stateless Authentication**: No server-side session storage required
6. **No user enumeration**: Login returns the same 401 for unknown email and wrong password

### Best Practices

1. **Always validate tokens** before performing sensitive operations
2. **Handle token expiry gracefully** in the frontend (use `tokenExpiresAt`)
3. **Use HTTPS in production** to protect tokens in transit
4. **Implement proper logout** by removing tokens from client storage
5. **Monitor token activity** for security auditing
6. **Rotate JWT secret** periodically in production
7. **Use short expiration times** for sensitive operations

## Testing Authentication

### Manual Testing

Seed accounts (migrations V2/V7/V8) all use the password `admin123`, e.g. `superadmin@wheelshift.com` (SUPER_ADMIN) and `admin@wheelshift.com` (ADMIN). **They work only with the `dev` profile** (`wheelshift.demo-accounts.enabled=true`). In every other profile `DemoAccountsFlywayCallback` disables them at startup: each demo account that still has the `admin123` hash is set to `INACTIVE`, its hash is replaced with a value no password matches, and its tokens are revoked. Demo addresses whose password was changed are left alone.

#### First administrator outside dev

On a new non-dev installation nobody can log in until an administrator exists. Set these variables for the first start (`BootstrapAdminInitializer`), then remove them:

| Variable | Meaning |
|----------|---------|
| `BOOTSTRAP_ADMIN_EMAIL` | Email of the first SUPER_ADMIN |
| `BOOTSTRAP_ADMIN_PASSWORD` | At least 12 characters; startup fails otherwise |
| `BOOTSTRAP_ADMIN_NAME` | Optional display name (default `Administrator`) |

It runs only while no `ACTIVE` SUPER_ADMIN exists. If an employee with that email already exists (for example the disabled `superadmin@wheelshift.com`), it is reactivated with the new password, granted SUPER_ADMIN, and its old tokens are revoked. Audited as `BOOTSTRAP_SUPER_ADMIN` (`CRITICAL`).

Startup also fails outside the `dev` and `test` profiles while `jwt.secret` is still the public default from `application.properties` (`JwtSecretGuard`), and in every profile when it is shorter than 32 bytes. Set `JWT_SECRET` (`openssl rand -hex 32`).

```bash
# Login and save token
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email": "admin@wheelshift.com", "password": "admin123"}' \
  | jq -r '.data.accessToken' > token.txt

# Use token for protected endpoint
curl -X GET http://localhost:8080/api/v1/auth/me \
  -H "Authorization: Bearer $(cat token.txt)"

# Validate token
curl -X GET http://localhost:8080/api/v1/auth/validate-session \
  -H "Authorization: Bearer $(cat token.txt)"

# Change password (the old token is revoked; the response carries a new one)
curl -X PUT http://localhost:8080/api/v1/auth/me/password \
  -H "Authorization: Bearer $(cat token.txt)" \
  -H "Content-Type: application/json" \
  -d '{"currentPassword": "admin123", "newPassword": "new-strong-password"}' \
  | jq -r '.data.accessToken' > token.txt

# Sign out of every session (all tokens revoked)
curl -X POST http://localhost:8080/api/v1/auth/logout-all \
  -H "Authorization: Bearer $(cat token.txt)"

# Logout
curl -X POST http://localhost:8080/api/v1/auth/logout \
  -H "Authorization: Bearer $(cat token.txt)"
```

### Unit Test Examples

Login logic lives in `AuthServiceImpl` and is covered by `AuthServiceImplTest`:

```java
@Test
void badCredentials() {
    when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("Bad credentials"));

    assertThatThrownBy(() -> authService.login(request()))
            .isInstanceOf(BadCredentialsException.class)
            .hasMessage(AuthServiceImpl.INVALID_CREDENTIALS); // "Invalid email or password"
    verify(jwtTokenProvider, never()).generateToken(any());
}

@Test
void success() {
    // ... mocks for authenticationManager, jwtTokenProvider, permissionService, dataScopeService
    AuthResponse response = authService.login(request());

    assertThat(response.getAccessToken()).isEqualTo(TOKEN);
    assertThat(response.getTokenType()).isEqualTo("Bearer");
    assertThat(response.getPermissions()).containsExactlyInAnyOrder("inquiries:read", "reports:export"); // role + custom
    assertThat(response.getTokenExpiresAt()).isEqualTo(expiry.toInstant());
}
```

## Configuration Reference

### application.properties

```properties
# JWT Configuration
jwt.secret=${JWT_SECRET:...CHANGE_IN_PRODUCTION}
jwt.expiration=${JWT_EXPIRATION_MS:86400000}

# CORS Configuration (comma list, patterns allowed, "*" rejected)
cors.allowed-origins=${CORS_ALLOWED_ORIGINS:http://localhost:3000,...}
```

### SecurityConfig.java

```java
.sessionManagement(session -> session
    .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
)
.authorizeHttpRequests(auth -> auth
    .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()   // SSE re-dispatches
    .requestMatchers("/api/v1/auth/**").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/v1/files/public/**").permitAll() // signed file URLs
    .requestMatchers("/api/v1/rbac/**").hasAnyAuthority(RBAC_AUTHORITIES)    // any rbac:* permission
    .anyRequest().authenticated()
)
.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
```

### JWT Token Structure

```json
{
  "sub": "1",
  "email": "admin@wheelshift.com",
  "iat": 1764843330,
  "exp": 1764929730
}
```

## Troubleshooting

### Common Issues

1. **401 on every request** (`TOKEN_EXPIRED`, `INVALID_TOKEN` or `AUTHENTICATION_REQUIRED` in `code` tells you which)
   - `TOKEN_EXPIRED`: check token expiration configuration
   - `INVALID_TOKEN`: the secret differs between environments or the token is malformed
   - `AUTHENTICATION_REQUIRED`: no `Authorization: Bearer` header reached the server
   - Verify system clock synchronization
   - Ensure token is being stored and sent correctly (read it from `response.data.data.accessToken`)

2. **403 Forbidden for admin user**
   - Verify user has correct roles assigned
   - Check RBAC configuration
   - Validate endpoint security rules
   - Ensure token contains correct claims

3. **Token not being accepted**
   - Check Authorization header format: `Bearer <token>`
   - Verify JWT secret matches between environments
   - Ensure token hasn't expired
   - Check for whitespace in token string

4. **CORS issues with Authorization header**
   - Add the frontend origin to `cors.allowed-origins` (env `CORS_ALLOWED_ORIGINS`)
   - Ensure `Access-Control-Allow-Headers` includes `Authorization`

### Debug Logging

Enable debug logging to troubleshoot authentication issues:

```properties
logging.level.com.wheelshiftpro=DEBUG
logging.level.org.springframework.security=DEBUG
logging.level.com.wheelshiftpro.security.JwtAuthenticationFilter=DEBUG
```

## Migration Notes

When upgrading or modifying the authentication system:

1. **Generate strong JWT secret** using secure random generator
2. **Update frontend** to use Authorization header instead of cookies
3. **Unwrap `ApiResponse`** in the frontend: auth payloads are now under `data`
4. **Handle the new login errors**: generic `401 AUTHENTICATION_FAILED` and `403 ACCOUNT_INACTIVE` (the old `404` user-not-found response no longer exists)
5. **Test token expiration** behavior thoroughly
6. **Verify RBAC compatibility** with existing roles/permissions
7. **Update CORS configuration** to allow Authorization header

### Generating JWT Secret

```bash
# Generate a secure random secret (256 bits)
openssl rand -base64 32

# Or use online tools like: https://www.grc.com/passwords.htm
```

---

*Last updated: December 5, 2026*
