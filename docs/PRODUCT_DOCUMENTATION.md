# WheelShift Pro — Product Documentation

**Version:** 1.4.0
**Last Updated:** December 5, 2026
**Status:** Production Ready

---

## Table of Contents

1. [Introduction](#1-introduction)
2. [Target Users](#2-target-users)
3. [Feature Overview](#3-feature-overview)
4. [Core Features](#4-core-features)
5. [Platform Features](#5-platform-features)
6. [Security & Authentication](#6-security--authentication)
7. [Technology Stack](#7-technology-stack)
8. [Database Overview](#8-database-overview)
9. [API Overview](#9-api-overview)
10. [Planned Features](#10-planned-features)

---

## 1. Introduction

WheelShift Pro is a comprehensive business management platform built for used vehicle dealerships. It covers the complete lifecycle of both cars and motorcycles — from purchase and inspection through inventory management, customer engagement, and final sale — all in one system.

The platform is designed for **multi-user dealership teams**, providing each role with a focused view of the tools and data relevant to their work, while giving management full visibility through powerful dashboards and reports.

---

## 2. Target Users

| Role | What They Do |
|------|--------------|
| **Super Admin** | Full system access — user management, role configuration, system settings |
| **Admin** | Day-to-day business operations, employee oversight, reporting |
| **Sales** | Client interactions, inquiry management, reservations and sales |
| **Inspector** | Vehicle inspection records and condition assessments |
| **Finance** | Financial transactions, pricing, commissions |
| **Store Manager** | Inventory management, storage allocation, vehicle movements |

---

## 3. Feature Overview

### Currently Available

| # | Feature | Category |
|---|---------|----------|
| 1 | Car Inventory Management | Core |
| 2 | Motorcycle Inventory Management | Core |
| 3 | Vehicle Inspections (Cars & Motorcycles) | Core |
| 4 | Vehicle Movement Tracking | Core |
| 5 | Storage Location Management | Core |
| 6 | Client (Customer) Management | Core |
| 7 | Employee Management | Core |
| 8 | Lead Management (Inquiries) | Core |
| 9 | Reservation System | Core |
| 10 | Sales Processing | Core |
| 11 | Financial Transaction Management | Core |
| 12 | Task Management (Kanban) | Core |
| 13 | Event Calendar | Core |
| 14 | File Storage & Management | Platform |
| 15 | Role-Based Access Control (RBAC) | Platform |
| 16 | In-App Notification System | Platform |
| 17 | Role-Specific Dashboards | Platform |
| 18 | Performance Caching (Redis) | Platform |
| 19 | JWT Authentication | Security |
| 20 | Data Scoping | Security |
| 21 | Resource-Level ACLs | Security |
| 22 | Audit Logging | Security |
| 23 | AI Similar Vehicle Recommendations | AI / Platform |
| 24 | AI Lead Scoring | AI / Platform |
| 25 | Email and Push Notifications (SMTP, Firebase) | Platform |

### Planned

| # | Feature | Category | Status |
|---|---------|----------|--------|
| 26 | Frontend Web Application (React/Next.js) | Product | 🚧 In Progress |
| 27 | Real-Time Dashboard Updates (notifications already stream over SSE) | Platform | 📋 Planned |
| 28 | Export Reports (PDF / Excel) | Platform | 📋 Planned |
| 29 | Two-Factor Authentication (2FA) | Security | 📋 Planned |
| 30 | OAuth2 / Social Login | Security | 📋 Planned |
| 31 | QR Code Generation for Vehicles | Core | 💡 Suggested |
| 32 | Customer Self-Service Portal | Core | 💡 Suggested |
| 33 | Bulk Import / Export (CSV) | Core | 💡 Suggested |
| 34 | AI-Powered Pricing Recommendations | Advanced | 💡 Suggested |
| 35 | Vehicle Price History Tracking | Core | 💡 Suggested |
| 36 | Appointment Booking System | Core | 💡 Suggested |
| 37 | Mobile App (iOS / Android) | Product | 💡 Suggested |
| 38 | Multi-Tenancy (Multiple Dealerships) | Platform | 💡 Suggested |
| 39 | WhatsApp Chatbot Integration | Platform | 💡 Suggested |

---

## 4. Core Features

The core sales flow runs from a lead (inquiry) through a reservation to a completed sale, with vehicle status, client purchase count, storage counts and financial records updated along the way:

![Sales pipeline: inquiry to reservation to sale](images/sales-pipeline.png)

Detail screens for cars, motorcycles, inquiries, reservations and tasks receive an `allowedActions` list from the API (for example `EDIT`, `MOVE`, `CHANGE_STATUS:MAINTENANCE`, `CONVERT_TO_SALE`), so the UI only offers actions the current user's role and the record's status allow.

### 4.1 Car Inventory Management

Track every car from purchase to sale.

- Add cars with full details — VIN, registration, model, year, color, mileage, engine specs
- Manage status: Available, Reserved, Sold, Maintenance (staff switch between Available and Maintenance manually; Reserved and Sold are set by the reservation and sale workflows, and sold cars become read-only)
- Assign cars to storage locations with live capacity validation
- Track purchase price, selling price, and margin (purchase price and margin are visible to administrators only)
- Store extended specifications: doors, seats, cargo capacity, acceleration, top speed
- Add features as a flexible list (e.g., sunroof, ABS, parking sensors)
- Attach photos (primary + gallery) and documents (RC, insurance)
- Advanced search and filtering by make, model, price range, status, location
- Full history trail — inspection records, movement logs, financial transactions

### 4.2 Motorcycle Inventory Management

Full inventory management for 2-wheelers with motorcycle-specific attributes.

- All the same lifecycle tracking as cars, tailored for motorcycles
- Extended status set: Available, Reserved, Sold, Maintenance, Inspection Pending, On Hold, Damaged, Transfer Pending, Exported
- Motorcycle-specific fields: engine number, chassis number, pollution certificate expiry, insurance expiry
- Accident history and finance status tracking, previous owners count
- Vehicle categories: Motorcycle, Scooter, Sport Bike, Cruiser, Off-Road, Touring, Naked, Cafe Racer
- Fuel types: Petrol, Electric, Hybrid
- Engine specs: type, power (BHP), torque (Nm), cooling system, fuel tank capacity
- Dimensions: length, width, height, wheelbase, ground clearance, kerb weight
- Braking: front/rear brake type, ABS availability
- Suspension: front and rear suspension type
- Features: electric start, kick start, digital console, USB charging, LED lights
- 80+ pre-loaded models across 10+ brands:
  - Honda, Hero, Yamaha, Royal Enfield, TVS, Bajaj, Suzuki, KTM, Ather, Ola Electric

### 4.3 Vehicle Inspections

Structured condition assessment records for both cars and motorcycles.

- Log condition across multiple categories (exterior, interior, mechanical, electrical, engine, brakes, tyres, suspension, body, etc.)
- Record accident history and required repairs with cost estimates
- Pass/fail status per inspection
- Attach inspection photos and upload report PDF
- Full inspection history per vehicle with timestamps

### 4.4 Vehicle Movement Tracking

Know where every vehicle is and how it got there.

- Log each time a vehicle moves between storage locations
- Record the employee who performed the move and the date/time
- Optional movement notes (motorcycles)
- Full movement history per vehicle, newest first (`GET /cars/{id}/movements`, `GET /motorcycles/{id}/movements`)

### 4.5 Storage Location Management

Manage multiple physical locations where vehicles are stored.

- Add facilities with address and contact information
- Set total capacity and track real-time occupancy
- Capacity automatically adjusts as vehicles are assigned or moved
- Vehicles cannot be assigned to locations at full capacity
- Attach a photo of the facility
- View all vehicles currently at any location

### 4.6 Client (Customer) Management

Centralized customer database with complete interaction history.

- Store client details: name, email, phone, location
- Automatic tracking of purchase count and last purchase date
- View all inquiries, reservations, and sales linked to a client
- Client status management — Active / Inactive
- Store profile photo and documents (ID proof, address proof)
- Advanced filtering by name, status, and location
- Lightweight lookup for pickers and autocomplete (`GET /clients/lookup?q=`)
- Identify top buyers and segment customers

### 4.7 Employee Management

Manage your dealership team and their system access.

- Employee profiles with department, position, and join date
- Status management — Active, Inactive, Suspended
- Assign roles for access control
- Track last login activity
- Profile photo storage
- Employee lookup for assignee pickers (`GET /employees/lookup?q=&role=&status=`) — available to every signed-in user, returns no contact data
- Self-service: every employee can change their own password and update their name, phone and profile photo; email, position, roles and status stay admin-only
- Per-employee performance (sales count, revenue, commission, average price) scoped to that employee, with optional date range
- Prevent accidental deletion of employees with active work assignments

### 4.8 Lead Management (Inquiries)

Capture and track every customer inquiry from first contact to sale.

- Record inquiries for cars or motorcycles
- Categorize by inquiry type and assign to a sales employee
- Status workflow: Open → In Progress → Responded → Closed (Open or In Progress can also be closed directly; Responded requires a response)
- Log responses with timestamps
- Convert an Open / In Progress inquiry into a reservation in one step, with a deposit amount and an optional expiry date (default 7 days)
- Reassign inquiries between employees
- Filter by status, employee, vehicle, or client
- Attach files (brochures, quotes, etc.)

### 4.9 Reservation System

Hold vehicles for interested customers with deposit management.

- Create reservations for a car **or** a motorcycle (exactly one) with expiry dates
- Record deposit amount and payment status
- Statuses: Pending, Confirmed, Fulfilled, Expired, Cancelled — new reservations start Confirmed; active reservations can be cancelled or expire; a reservation converted to a sale becomes Fulfilled and is closed
- Background scheduler (every 5 minutes) automatically detects and expires overdue reservations and releases the vehicle
- One active reservation per vehicle enforced at all times; a vehicle can be reserved again after an earlier reservation was cancelled or expired
- Vehicle status automatically updates on reservation changes
- Convert a confirmed reservation to a sale once the deposit is marked paid (by Sales or Finance)
- Attach reservation documents (deposit receipts, agreements)

### 4.10 Sales Processing

Record and manage every completed vehicle sale.

- Record sale price, payment method, and handling employee
- Automatic commission calculation based on a configurable rate
- Sell a car or a motorcycle (exactly one per sale); vehicle status automatically moves to SOLD and the sale is posted to the ledger against that vehicle
- Client purchase count automatically updated on sale
- Attach sale documents (invoice, receipt, agreement)
- Date-range filtering and sales analytics
- Commission summaries per employee
- Deleting a sale (Super Admin) also removes its own ledger entry; it is refused only if other money (for example a refund or fee) was recorded for the vehicle after the sale

### 4.11 Financial Transaction Management

Track all income and expenses linked to vehicles.

- Log transactions by category: Purchase, Sale, Repair, Insurance, Maintenance, and more
- Link every transaction to a specific car or motorcycle
- Financial summary by transaction type, with sales broken down by payment method
- Attach vendor details and receipt/invoice files
- Filter by type, date range, or vehicle
- Per-vehicle profitability view
- Expense summaries and financial reporting

### 4.12 Task Management

Assign and track internal work with a Kanban-style workflow.

- Create tasks with title, description, priority (Low / Medium / High / Critical), and due date
- Assign tasks to any employee
- Status workflow: To Do → In Progress → Review → Done (assignees move their task forward to Review; managers can set any status)
- Kanban board endpoint returning all four columns with totals (`GET /tasks/board`)
- Tags for grouping and filtering
- Overdue task detection and alerts
- Attachment support
- Employee workload overview

### 4.13 Event Calendar

Schedule and manage business events and appointments.

- Create events with type, title, date, and start/end time
- Link an event to a car or motorcycle
- Link an event to a client, add up to 50 employee attendees, and record a location and free-text notes
- View a client's appointments and an employee's calendar (events they attend)
- Event types: Inspection, Test Drive, Sale, Reservation, Meeting, Servicing, and more
- Attach files and documents to events
- Notification integration for event reminders (reminders currently go to store managers and admins, not yet to attendees)

### 4.14 AI Similar Vehicle Recommendations

Hybrid AI-powered similarity engine that surfaces vehicles a customer is likely to be interested in.

- Retrieve up to 20 similar cars or motorcycles for any vehicle in inventory
- Powered by the WheelShift AI Service (FastAPI microservice) using hybrid similarity scoring — combines structured attributes (make, model, year, price, mileage) with semantic embeddings
- Results enriched server-side with live DB data: primary image URL, storage location name, and current status
- Graceful degradation — returns an empty list with a warning flag when the AI service is unavailable, so inventory pages never break
- Cached results propagated from the AI service layer for low-latency repeated requests
- Configurable result limit (`limit` query param, 1–20, default 5)
- Requires authentication; available to all authenticated roles

### 4.15 AI Lead Scoring

AI-powered lead scoring that automatically ranks inquiries by conversion likelihood, helping sales teams focus on the hottest prospects first.

- Score any inquiry on demand — returns a 0–100 conversion likelihood score and a priority tier: **Hot**, **Warm**, or **Cold**
- **Batch scoring** — score up to 50 inquiries in a single API call, designed for enriching the sales-dashboard inquiry list on every page load
- Per-signal breakdown showing how each factor contributed to the score:
  - Purchasing history (max 30 pts)
  - Inquiry type / intent category (max 20 pts)
  - Best reservation status (max 15 pts)
  - Inquiry frequency in the last 90 days (max 15 pts)
  - Response engagement — status and latency (max 10 pts)
  - Vehicle price band (max 10 pts)
- Results enriched server-side with inquiry context: client name, email, inquiry type, status, and assigned employee
- `aiAvailable` flag on every response — when the AI service is unreachable, score and priority are `null` and inquiries still render without the score badge
- Cached scores served from the AI service Redis layer (15-minute TTL) for sub-10ms repeated calls
- Endpoints: `GET /api/v1/lead-scoring/inquiries/{id}` (single) · `POST /api/v1/lead-scoring/inquiries/batch` (up to 50)
- Accessible to: `SUPER_ADMIN`, `ADMIN`, `SALES`, `STORE_MANAGER`

---

## 5. Platform Features

### 5.1 File Storage & Management

Centralized file management for everything in the system.

- Upload images, PDFs, Word documents, Excel files, and CSVs
- Each file gets a unique UUID for safe referencing independent of storage location
- File links in API responses are signed and expire (valid for at least 2 hours), so images can be shown directly in the browser without exposing a login token
- Allowed file types and size limits are published by the API (`GET /meta/file-types`)
- File status: Active, Archived, Deleted
- Track who uploaded a file, when, and from where
- File access logs — every view, download, or delete is recorded
- Storage architecture supports seamless migration to cloud (AWS S3) without changing business logic
- Every entity in the system supports file attachments where relevant

### 5.2 Role-Based Access Control (RBAC)

Layered access control that ensures each person sees and does only what they should.

**6 Built-in Roles:**

| Role | Access Level |
|------|-------------|
| SUPER_ADMIN | All permissions, unrestricted |
| ADMIN | Employee management, reporting, location management |
| SALES | Inquiries, reservations, sales, client interactions |
| INSPECTOR | Vehicle inspections, movements |
| FINANCE | Financial transactions, sales reporting, commissions |
| STORE_MANAGER | Vehicle inventory, storage, movements, tasks |

**Permission System:**
- A fixed catalog of 75 permissions in `resource:action` format (e.g. `cars:write`, `inquiries:assign`, `rbac:roles:assign`); every API endpoint checks one
- Each role carries a fixed set of permissions (SUPER_ADMIN: all); roles and their permissions are defined by the product and cannot be edited at runtime
- Employees can have multiple roles
- Custom per-employee grants of catalog permissions for exceptional cases (e.g. let an inspector read inquiries for a week); they take effect immediately
- Built-in safeguards: nobody can change their own access, only a SUPER_ADMIN can hand out the SUPER_ADMIN/ADMIN roles or touch a SUPER_ADMIN's access or account, and the last SUPER_ADMIN cannot be removed or deactivated

**Data Scopes** — Control what data each employee can see:
- **Location Scope** — Restrict everything tied to a vehicle or place (cars, motorcycles, storage locations, inspections, inquiries, sales, reservations, ledger entries, events) to specific storage locations
- **Assignment Scope** — Show only the employee's own inquiries, tasks, sales and events, and only "their" clients (clients they handle, plus new clients nobody has claimed yet) and those clients' reservations
- **Department Scope** — The same, widened to records owned by anyone in the listed departments; also limits the employee directory to those departments
- Scopes apply everywhere, including statistics, totals and every dashboard; opening a record outside the scope is denied with `403 DATA_SCOPE_DENIED`

**Resource-Level ACLs** — Per-record access control for sensitive data:
- Extend access for an individual car, client, inquiry, reservation, sale or transaction beyond the employee's permissions
- Grant READ, WRITE, or ADMIN access per record per employee or role; a grant is honoured when reading (`GET /{id}`) or updating (`PUT /{id}`) the record, while delete is never granted this way
- Applies to cars, clients, inquiries, reservations, sales and financial transactions (not motorcycles or tasks)

📖 See [RBAC guide](rbac/README.md) for full details.

### 5.3 Notification System

Automated, event-driven notifications to keep the team informed.

**Currently Available:**
- In-app notifications with badge counts and read/unread state
- Real-time delivery over Server-Sent Events (SSE): the client gets a short-lived, single-use stream ticket and opens a native `EventSource`
- Per-employee preferences — opt in or out per event type (managed by each employee for themselves)
- Quiet hours support — no notifications outside configured working hours
- Digest mode — batch notifications into periodic summaries

**Other channels:** email (SMTP) and push notifications to the mobile app (Firebase); each is only logged until its credentials are configured

**Automatic Notification Triggers:**
- Inquiry assigned to an employee
- Reservation created or about to expire
- Sale completed
- Task assigned or overdue
- Vehicle inspection due
- Storage location nearing full capacity

**Template System:**
- Reusable message templates with variable placeholders (e.g., `{{clientName}}`, `{{vehicleModel}}`)
- Templates are channel-specific and versioned
- Full delivery tracking with retry on failure

📖 See [Notifications Guide](features/notifications/README.md) for full details.

### 5.4 Role-Specific Dashboards

Every role gets a dashboard showing the metrics most relevant to their work.

| Role | Key Metrics |
|------|-------------|
| **Admin** | Total vehicles, revenue, employee performance, low-stock alerts, recent activity |
| **Sales** | Personal sales, active inquiries, assigned reservations, commission tracking, conversion rates |
| **Inspector** | Pending inspections, failed inspection alerts, repair cost analysis |
| **Finance** | Revenue and profit summary, expense breakdown, commission summaries |
| **Store Manager** | Inventory by location, storage utilization, vehicle movements |

All dashboards support date-range filtering and are cached for fast load times. `GET /dashboard/me` picks the right dashboard for the signed-in user (highest-privilege role).

📖 See [Dashboard Guide](features/dashboard/README.md) for full details.

### 5.5 Performance Caching

A caching layer powered by Redis keeps the platform fast as data grows.

- Dashboards (per employee, 5 min), the car/motorcycle model catalogues (1 h) and the role/permission reference data (2 h) are cached in Redis
- Dashboards are automatically refreshed after any write (the 5-minute TTL is only a fallback); the model catalogues are cleared on every model change
- Dashboard figures are computed by database aggregates, so they stay fast as the data grows
- Significantly faster page loads for read-heavy views
- Supports Redis Cluster for high-availability deployments

📖 See [Redis Caching Guide](caching/REDIS_CACHING_GUIDE.md) for full details.

---

## 6. Security & Authentication

### JWT Authentication

WheelShift Pro uses **JSON Web Token (JWT)** based authentication.

1. Employee submits email and password to `/api/v1/auth/login`
2. Credentials are verified and a signed JWT (HS256) is returned together with the employee's roles, effective permissions and data scopes
3. The client includes the token via `Authorization: Bearer <token>` on every request
4. The token carries the employee's identity and roles — no server-side session required
5. Token expiry is configurable (default: 24 hours, `JWT_EXPIRATION_MS`). The mobile app can stay signed in with a refresh token (30 days, renewed on use)
6. On logout, the client discards the token

Wrong email and wrong password produce the same error (no account enumeration). Valid credentials on an inactive or suspended account are refused with a distinct "account inactive" error.

**Known limitation:** a deactivated employee — or one who has just changed their password — keeps access with an already-issued token until it expires.

### Password Security

- Passwords are stored as BCrypt hashes — never in plain text
- Password strength requirements enforced at registration and on self-service password change (8–128 characters; the current password is required)

### Authorization Layers

Access is evaluated in order, and denied if no rule grants it:

1. **Authentication** — a valid JWT identifies the employee; their permissions are their roles' permissions plus any custom grants (SUPER_ADMIN holds them all)
2. **Permission gate** — every endpoint requires a specific permission (e.g. `cars:write`)
3. **Resource ACL** — explicit per-record grants, ORed onto the permission check for reading and updating a record by id; a READ grant also lets a scoped employee see that car, client, inquiry, reservation, sale or transaction outside their data scope
4. **Ownership** — personal resources (notifications, preferences, own profile) only for their owner or a notifications admin
5. **Data scope** — location / assignment / department filters, applied in every module and dashboard (SUPER_ADMIN is never scoped)
6. **Default deny** — access denied if no rule grants it

### What's Protected

- Parameterized queries throughout (no SQL injection risk)
- All inputs validated at the API boundary
- HTTPS enforced in production
- All secrets (DB password, JWT key, file-URL signing key) via environment variables — never hardcoded
- Method-level authorization (`@PreAuthorize`) with a specific permission on every endpoint, verified by an automated access-matrix test
- CORS restricted to configured origins (`CORS_ALLOWED_ORIGINS`; wildcard `*` is rejected)
- Real-time notification streams are authenticated with single-use 60-second tickets instead of putting the JWT in the URL
- Roles and permissions are fixed in code; RBAC changes (roles, grants, scopes, ACLs) are guarded against privilege escalation and audited
- Super admin account is protected from modification by other admins

### Planned Security Enhancements

- Two-Factor Authentication (2FA) via TOTP
- OAuth2 / Social login (Google, Microsoft)
- Per-endpoint API rate limiting
- IP-based access restrictions for admin endpoints

---

## 7. Technology Stack

![System architecture](images/system-architecture.png)

The backend is a single Spring Boot application. Requests pass through the security filter chain (correlation ID, sorting, JWT / SSE-ticket authentication) to the controllers and services, which use MySQL for persistence, Redis for caching, SSE tickets and pub/sub, Kafka for notification jobs, file storage (local by default; S3 or hybrid configurable) for uploads, and the separate WheelShift AI Service for recommendations and lead scoring.

| Layer | Technology | Version |
|-------|-----------|---------|
| **Language** | Java | 17 |
| **Framework** | Spring Boot | 4.0.3 |
| **Database** | MySQL | 8.0+ |
| **Cache** | Redis | 7.x |
| **Authentication** | JWT (jjwt) | 0.12.x |
| **ORM** | Hibernate / JPA | 6.x |
| **Schema Migrations** | Flyway | 9.x |
| **Build tool** | Maven | 3.9+ |
| **Containerization** | Docker + Docker Compose | — |
| **Messaging** | Apache Kafka (Spring Kafka) | — |
| **Scheduling** | Spring `@Scheduled` + ShedLock (Redis) | 5.13.0 |
| **API Documentation** | SpringDoc OpenAPI (Swagger UI) | 2.7.0 |
| **AI Integration** | WheelShift AI Service (WebClient / FastAPI) | — |
| **Frontend** *(Planned)* | React + Next.js | — |

---

## 8. Database Overview

The database has **30+ tables** managed through Flyway versioned migrations (V1–V49).

| Group | Tables |
|-------|--------|
| **Cars** | `car_models`, `cars`, `car_inspections`, `car_movements` |
| **Motorcycles** | `motorcycle_models`, `motorcycles`, `motorcycle_inspections`, `motorcycle_movements` |
| **Operations** | `storage_locations`, `clients`, `employees`, `inquiries`, `reservations`, `sales`, `financial_transactions`, `tasks`, `events`, `event_attendees` |
| **Audit** | `audit_logs` |
| **RBAC** | `roles`, `permissions`, `role_permissions`, `employee_roles`, `employee_permissions`, `employee_data_scopes`, `resource_acl` |
| **Notifications** | `notification_events`, `notification_jobs`, `notification_deliveries`, `notification_templates`, `notification_preferences`, `notification_providers`, `notification_digests` |
| **Files** | `file_metadata`, `file_access_logs` |

📊 Full Entity-Relationship diagram: [DATABASE_DESIGN.md](DATABASE_DESIGN.md)

---

## 9. API Overview

All endpoints are under `/api/v1/` and require a `Authorization: Bearer <token>` header (except `/auth/login`, signed file links `/files/public/{fileId}`, and the ticket-authenticated SSE stream).

**Contract at a glance:**
- Every JSON response uses the envelope `{ success, message, data, timestamp }`; deletes and actions return `200` with `data: null`. Errors use a separate RFC-7807-style body (`type, title, status, detail, instance, code, timestamp, errors[]`) — `400` bad input, `401` not signed in (`AUTHENTICATION_REQUIRED`, `TOKEN_EXPIRED` or `INVALID_TOKEN`), `403` forbidden / inactive account, `404` not found, `409` business rule, `422` validation.
- Lists accept `page` (0-based), `size` (max 100) and `sort=field,asc|desc`, and return `PageResponse`.
- Date-times are UTC ISO-8601 with `Z` (`2026-12-04T10:15:30Z`).
- Actions (status change, move, assign, deposit, conversions) take a JSON body, e.g. `PUT /cars/{id}/status {"status":"MAINTENANCE"}`.

| Category | Base Path | Description |
|----------|-----------|-------------|
| **Authentication** | `/api/v1/auth` | Login, logout, current session (`/me`), session validation, self-service password (`/me/password`) and profile (`/me/profile`) |
| **Car Models** | `/api/v1/car-models` | Car model catalog |
| **Cars** | `/api/v1/cars` | Car inventory, status, move, movement history (`/{id}/movements`), statistics |
| **Motorcycle Models** | `/api/v1/motorcycle-models` | Motorcycle model catalog |
| **Motorcycles** | `/api/v1/motorcycles` | Motorcycle inventory, status, move, movement history (`/{id}/movements`) |
| **Car Inspections** | `/api/v1/car-inspections` | Car inspection records |
| **Motorcycle Inspections** | `/api/v1/motorcycle-inspections` | Motorcycle inspection records |
| **Storage Locations** | `/api/v1/storage-locations` | Facility management |
| **Clients** | `/api/v1/clients` | Customer profiles, lookup (`/lookup`) |
| **Employees** | `/api/v1/employees` | Staff management, lookup (`/lookup`), performance |
| **Inquiries** | `/api/v1/inquiries` | Lead tracking, assign, convert to reservation |
| **Reservations** | `/api/v1/reservations` | Vehicle holds, cancel, deposit status, convert to sale |
| **Sales** | `/api/v1/sales` | Sale transactions |
| **Financial Transactions** | `/api/v1/financial-transactions` | Expense and income records |
| **Tasks** | `/api/v1/tasks` | Task management, Kanban board (`/board`) |
| **Events** | `/api/v1/events` | Calendar events with client, attendees, location and notes |
| **Files** | `/api/v1/files` | Upload (`/upload`, `/upload/batch`), retrieval, signed public links (`/public/{fileId}`) |
| **RBAC** | `/api/v1/rbac/*` | Roles and the permission catalog/matrix (read-only), employee roles, custom permission grants, data scopes (`/rbac/employees/{id}/scopes`), ACLs (`/rbac/acl/{type}/{id}`) |
| **Notifications** | `/api/v1/notifications/*` | Current-user inbox (`/me`), unread count, mark all read, SSE stream (`/stream-ticket`, `/stream/me`), preferences (`/preferences/me`) |
| **Dashboard** | `/api/v1/dashboard/*` | Role-specific dashboard data; `/me` picks the dashboard for the signed-in user |
| **Metadata** | `/api/v1/meta` | Enum values and labels (`/enums`), allowed file types and size limit (`/file-types`) |
| **Recommendations** | `/api/v1/recommendations/*` | AI-powered similar vehicle recommendations |
| **Lead Scoring** | `/api/v1/lead-scoring/*` | AI-powered inquiry lead scoring (single + batch) |

Interactive API documentation: `http://localhost:8080/swagger-ui.html` (OpenAPI JSON at `/api-docs`; export to `docs/api/openapi.json` with `scripts/export-openapi.sh` or `mvn -Popenapi -DskipTests verify`).

**Known open issues:** `GET /cars/search` ignores the `vin` parameter; the financial-transaction payment-method endpoint and search filter fail because transactions have no payment method; task status transitions are not enforced server-side; event reminders do not yet go to attendees.

---

## 10. Planned Features

### In Progress

| Feature | Details |
|---------|---------|
| **Frontend Application** | React + Next.js web app covering all roles and dashboards |
| **Test Coverage >80%** | Expanding the automated test suite |
| **AI Service (Extended)** | Additional AI capabilities — smart pricing, inventory health, demand forecasting |

📖 See [AI Service Overview](AI_SERVICE_OVERVIEW.md) for architecture and implementation plan.

### Planned (Committed)

| Feature | Details |
|---------|---------|
| **Real-Time Updates** | Live dashboard updates (notifications already stream in real time over SSE) |
| **Export Reports** | Download dashboards and reports as PDF or Excel |
| **Two-Factor Authentication** | TOTP-based 2FA for all employee accounts |
| **OAuth2 / Social Login** | Login with Google or Microsoft work accounts |
| **API Rate Limiting** | Per-endpoint throttling to prevent abuse |
| **Integration Tests** | Full end-to-end API test suite |

### Suggested (Under Consideration)

| Feature | Details |
|---------|---------|
| **QR Code for Vehicles** | Generate scannable QR codes linking directly to a vehicle profile |
| **Customer Portal** | Allow clients to view their inquiries, reservations, and purchase history |
| **Bulk Import / Export (CSV)** | Import inventory and client data from CSV; export records to CSV/Excel |
| **Appointment Booking** | Let clients schedule test drives or service appointments online |
| **Vehicle Price History** | Log and display every price change made to a vehicle over its lifetime |
| **Mobile App** | Native iOS and Android app for field use by sales and inspection staff |
| **Multi-Tenancy** | Run multiple dealership branches from a single installation with data isolation |
| **WhatsApp Chatbot** | Automated chatbot for client inquiries, reservation status, and updates |
| **Predictive Maintenance Alerts** | Alert staff when a vehicle is likely due for servicing based on mileage/age |
| **CRM Integrations** | Sync leads and clients with Salesforce, HubSpot, or similar platforms |
| **Accounting Integrations** | Push financial data to QuickBooks, Xero, or Tally |
| **VIN Auto-Fill** | Fetch vehicle specs automatically from a VIN lookup service |
| **AI Smart Pricing** | Suggest optimal selling prices based on historical sales, condition, and market trends (AI Service) |
| **AI Inventory Health Score** | Flag slow-moving vehicles with suggested actions before they stall too long (AI Service) |
| **AI Vehicle Description Generator** | Auto-generate ready-to-publish listing descriptions from vehicle specs (AI Service) |
| **AI Demand Forecasting** | Predict which vehicle categories will sell well next quarter to guide purchasing (AI Service) |
| **AI Transaction Anomaly Detection** | Flag unusual financial patterns like underpriced sales or suspicious discounts (AI Service) |

---

## Appendix: Glossary

| Term | Definition |
|------|------------|
| **VIN** | Vehicle Identification Number — unique 17-character code identifying a vehicle |
| **JWT** | JSON Web Token — a signed, self-contained token used for stateless authentication |
| **RBAC** | Role-Based Access Control — roles carry permissions; every endpoint checks a permission |
| **ACL** | Access Control List — per-record grants that extend an employee's permissions for one record |
| **Data Scope** | Restriction on which records an employee can see (by location, department, or assignment) |
| **API** | Application Programming Interface — the backend endpoints clients communicate with |
| **KPI** | Key Performance Indicator — a measurable business metric displayed on dashboards |
| **TTL** | Time To Live — how long a cached value is kept before it is refreshed |
| **Flyway** | Database migration tool that applies and tracks versioned SQL schema changes |

---

**Document Version:** 1.4.0
**Last Updated:** December 5, 2026
**Next Review:** March 2027
