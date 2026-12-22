# WheelShift Pro — Client Onboarding & Multi-Tenancy Plan

**Status:** Proposal (nothing in this document is built yet)
**Audience:** Product owner / sole developer
**Baseline:** branch `fix/data-scopes-everywhere-and-quirks` (on top of `bd0d92e`), where data scopes are enforced in every module.

---

## Contents

1. [Summary](#1-summary)
2. [Where the code is today](#2-where-the-code-is-today)
3. [The pitch](#3-the-pitch)
4. [Gap analysis: one dealership vs. many](#4-gap-analysis-one-dealership-vs-many)
5. [Role model for a SaaS](#5-role-model-for-a-saas)
6. [Tenancy architecture](#6-tenancy-architecture)
7. [Onboarding flow](#7-onboarding-flow)
8. [Platform admin console](#8-platform-admin-console)
9. [Data model and migrations](#9-data-model-and-migrations)
10. [Security and compliance](#10-security-and-compliance)
11. [Phased roadmap](#11-phased-roadmap)
12. [Open decisions](#12-open-decisions)

---

## 1. Summary

- **Today WheelShift Pro is a single-dealership application.** There is no organisation or tenant concept anywhere in the code or schema. One set of employees shares one set of data, and `SUPER_ADMIN` sees everything.
- **You can sell it now, but only one dealership per deployment.** Sign the first dealership as a design partner on its own instance (own database, Redis, storage). That needs about 3 weeks of hardening (Phase 0), not multi-tenancy.
- **For many dealerships, use one shared database with an `organisation_id` column on every business table.** Enforce it with Hibernate `@TenantId`, a request-scoped tenant context, tenant-scoped unique keys and cache keys, and an automated isolation test suite. Keep a path to give large dealer groups their own database.
- **Split the role model in two.** *Platform* users (you, support) live outside any organisation and enter one only through audited, consented support sessions. *Organisation* roles reuse today's six roles, with `SUPER_ADMIN` becoming the dealership **Owner**.
- **Onboarding is assisted at first and self-service later:** you provision an organisation, the owner gets an email invitation, then a setup wizard covers branches, staff (from role templates with scope presets), and CSV imports, ending in a go-live checklist.
- **Rough total for a solo developer: 14–20 weeks** across five phases. Each phase ends with something you can demo or sell.

---

## 2. Where the code is today

Every claim below was checked against the code at the baseline commit.

### 2.1 No tenant concept

| Fact | Evidence |
|------|----------|
| No organisation/tenant/dealership entity, column, or property | A case-insensitive search for `tenant`, `organisation`, `organization`, `org_id` and `dealership_id` across `src/main` (Java, SQL, properties) finds nothing |
| All entities share one keyspace | `entity/*.java`, `entity/rbac/*.java`, `entity/notifications/*`. `BaseEntity` only carries `createdAt`/`updatedAt` |
| Database is MySQL, schema managed by Flyway V1–V47 | `application.properties` (`jdbc:mysql://…/wheelshift_db`, `spring.flyway.locations=classpath:db/migration`, `ddl-auto=validate`) |
| Stack: Spring Boot 4.0.3 (Hibernate 7), jjwt 0.12.3 | `pom.xml` |
| Multi-tenancy is listed only as a "Suggested" feature, worded as "multiple dealership **branches**" | `docs/PRODUCT_DOCUMENTATION.md` §3 (#38) and §10. That wording mixes up branches (which scopes already handle) with tenants |

### 2.2 Authentication

| Fact | Evidence |
|------|----------|
| The JWT carries only `sub` (employee id) and `email`. It lasts 24 h and has no tenant claim; neither do the mobile app's refresh tokens (`refresh_tokens`, V46), so both need the tenant | `security/JwtTokenProvider.java` |
| The principal is reloaded from the DB on every request, so roles and permissions apply immediately | `security/JwtAuthenticationFilter.java`, `docs/rbac/README.md` §2 |
| Tokens cannot be revoked. A deactivated employee keeps a working token for up to 24 h | `docs/rbac/README.md` §10 #4, `docs/IMPLEMENTATION_STATUS.md` "Known gaps" |
| Auth endpoints are login, me, change password, update profile, validate-session and logout. There is **no forgot/reset password, invitation or email verification** | `controller/AuthController.java` |
| Employees are created by an admin who sets the password directly | `dto/request/EmployeeRequest.java` (`password` field), `POST /api/v1/employees` |
| Employee email is globally unique | `Employee.java` `uk_employee_email`, `V1__Initial_Schema.sql` |

### 2.3 RBAC

| Fact | Evidence |
|------|----------|
| Roles are a **fixed enum** of six: `SUPER_ADMIN, ADMIN, SALES, INSPECTOR, FINANCE, STORE_MANAGER`. `roles.name` is unique and all six are seeded, so `POST /rbac/roles` cannot create anything new | `enums/rbac/RoleType.java`, `entity/rbac/Role.java`, `dto/request/rbac/RoleRequest.java` (`name` is a `RoleType`), `V5__Seed_RBAC_Data.sql` |
| Endpoints are gated by **role name** (`@PreAuthorize("hasAnyRole(...)")`). 48 permissions exist and load as authorities, but **no endpoint checks them**. Custom per-employee permissions therefore change `/auth/me` and nothing else | `docs/rbac/README.md` §1 and §10 #3 |
| `SUPER_ADMIN` appears in every `@PreAuthorize`, passes every ACL check, and is never scope-restricted | `service/impl/rbac/DataScopeFilterImpl.java` (`isSuperAdmin`), `security/RecordAccess.java` |
| Data scopes: `LOCATION`, `DEPARTMENT`, `ASSIGNMENT` × `INCLUDE`/`EXCLUDE`, with string `scope_value` | `entity/rbac/EmployeeDataScope.java`, `enums/rbac/ScopeType.java`, `ScopeEffect.java` |
| LOCATION, ASSIGNMENT and DEPARTMENT scopes are enforced in every module: lists, by-id access, statistics and all dashboards (module table in the RBAC doc) | `docs/rbac/README.md` §6, `service/rbac/ScopeContext.java`, `utils/ScopeSpecifications.java` |
| DEPARTMENT scope limits owned records (inquiries, tasks, sales, events, clients, reservations) to owners in the listed departments, and the employee directory to those departments. `Employee.department` is still free text, compared case-insensitively | `service/rbac/DepartmentScope.java`, `entity/Employee.java` |
| Per-record ACLs exist for CAR, CLIENT, INQUIRY, RESERVATION, SALE and TRANSACTION, with levels READ < WRITE < ADMIN, on `GET/PUT /{id}` only | `entity/rbac/ResourceACL.java`, `enums/rbac/ResourceType.java`, `AccessLevel.java` |
| **An `ADMIN` can assign any role, including `SUPER_ADMIN`, to any employee, including themselves.** The service has no guard | `controller/rbac/EmployeeRoleController.java` (`POST /{employeeId}/roles/{roleId}` allows `SUPER_ADMIN`,`ADMIN`), `service/impl/rbac/RoleServiceImpl.assignRoleToEmployee` |
| An `ADMIN` can also edit their own data scopes and remove their own restrictions | `controller/rbac/DataScopeController.java` (SA/AD); `DataScopeServiceImpl` has no self-check |
| Guard: you cannot delete the last `SUPER_ADMIN`. This guard is global, not per dealership | `service/impl/EmployeeServiceImpl.java:163` (`LAST_SUPER_ADMIN`) |

### 2.4 Infrastructure

| Fact | Evidence |
|------|----------|
| Redis caching covers the five role dashboards only, keyed by `employeeId`. Writes clear the dashboard caches wholesale | `service/impl/DashboardServiceImpl.java`, `config/RedisConfig.java`, `config/DashboardCacheEvictionAspect.java` |
| Kafka topics `notification.jobs.inapp` and `notification.jobs.email` exist. **Only the in-app topic has a consumer**, so email jobs are published and never delivered. The project has no mail dependency | `config/KafkaConfig.java` (comment: "ready when email is implemented"), `messaging/NotificationKafkaConsumer.java`, `pom.xml` |
| Files are stored on local disk under `uploads/<type>/`. `application-prod.properties` sets `file.storage.type=s3`, but **no code reads that property and no S3 client exists**, so production also writes to local disk | `service/impl/FileStorageServiceImpl.java`, `application-prod.properties` |
| Five schedulers run globally: event reminders, notification digest, overdue tasks, reservation expiry and storage capacity | `scheduler/*.java`, `config/ShedLockConfig.java` |
| The AI service **reads the MySQL database directly**, and similar-vehicle lookups take only `vehicleId`/`type`/`limit` | `docs/AI_SERVICE_OVERVIEW.md` §8, `client/*` (`/api/ai/vehicles/similar`) |
| Demo data and accounts (including `superadmin@wheelshift.com` / `admin123`) are seeded by **versioned** migrations V2, V7 and V8. Those run in every environment, production included | `db/migration/V2__Seed_Data.sql`, `V7__…`, `V8__…`, single Flyway location |
| `spring.flyway.clean-disabled=false` is set in the base config and production does not override it | `application.properties`, `application-prod.properties` |
| V2 seeds storage locations and employees only, **no vehicles, clients or sales**, so there is no ready demo dataset | `V2__Seed_Data.sql` |
| ArchUnit is already in the test suite, which makes it easy to add tenant rules | `src/test/java/com/wheelshiftpro/ArchitectureRulesTest.java` |

---

## 3. The pitch

### 3.1 Who buys

| Segment | Profile | What they care about | Fit today |
|---------|---------|----------------------|-----------|
| **Single used-vehicle dealership** | 1 lot/showroom, 3–15 staff, owner on the floor | Knowing what's in stock, not losing leads, knowing what made money | Good (one instance per dealer) |
| **Multi-branch dealer group** | 2–10 branches/yards, 15–100 staff, owner + branch managers | Seeing every branch from one screen while each branch sees only its own data, and controlling stock movement between yards | Good once scope coverage is complete (this branch) |
| **Two-wheeler + four-wheeler dealers** | Sell motorcycles and cars, often in the same yard | One system for both | Strong. Few tools handle both well |
| **Large groups / franchises** | 10+ branches, regional managers, accountants | Audit, isolation, exports, SSO | Later (needs Phases 1–4 and dedicated DB) |

### 3.2 Problems per persona → modules

| Persona (role) | Pain today (spreadsheets, WhatsApp, paper) | What WheelShift gives them | Modules |
|----------------|--------------------------------------------|---------------------------|---------|
| **Owner** (`SUPER_ADMIN` → Owner) | No live view of stock value, ageing, sales and cash across branches. No idea who did what | Admin dashboard, finance ledger, audit log of every write, branch-level reporting | Dashboards, Financial transactions, Audit log, Employees, RBAC |
| **Branch manager** (`ADMIN` + LOCATION scope) | Manages a branch, can't see it cleanly. Staff step on each other's leads | Branch-scoped inventory, leads, tasks and team. Assigns inquiries and tasks | Inventory, Inquiries, Tasks, Events, Employees |
| **Salesperson** (`SALES` + ASSIGNMENT) | Leads lost in chats. Double-selling reserved vehicles | Own lead queue, AI lead score (Hot/Warm/Cold), reservations with expiry, sale conversion | Inquiries, AI lead scoring, Reservations, Sales, Clients, AI similar vehicles |
| **Inspector** (`INSPECTOR`) | Paper checklists, photos scattered across phones | Structured car and motorcycle inspections with files attached | Inspections, File storage |
| **Finance** (`FINANCE`) | Reconciling sales to cash by hand | Ledger of purchases, sales and expenses tied to vehicles; finance dashboard | Financial transactions, Sales, Dashboards |
| **Yard / store manager** (`STORE_MANAGER`) | Doesn't know what's where. Yards overflow | Storage locations with capacity, movement history, capacity alerts | Storage locations, Movements, Capacity scheduler |

### 3.3 What is different

| Differentiator | Honest status |
|----------------|---------------|
| **Role + location scoping** for multi-branch groups (a branch rep sees only their branch, a regional manager sees three, finance sees all) | Built: every module, statistic and dashboard follows the employee's location, assignment and department scopes |
| **Per-record exceptions (ACLs):** lend one vehicle or lead to someone outside their scope | Built for `GET/PUT /{id}`. Lists do not include ACL-granted records |
| **Cars and motorcycles** in one system, with separate model catalogues, inspections and movements | Built |
| **AI lead scoring** (0–100, Hot/Warm/Cold with per-signal breakdown) and similar-vehicle recommendations | Built in the backend. Needs the separate AI service running. **Not tenant-aware** (Section 4) |
| **Full audit trail**, with RBAC changes logged at CRITICAL | Built |
| **Real-time in-app notifications** (SSE) with digests | Built. **Email is not delivered** |

### 3.4 What not to promise yet

| Don't promise | Why |
|---------------|-----|
| Custom roles | Roles are a fixed enum (Section 2.3) |
| "Fine-grained custom permissions" | No endpoint checks permissions |
| Department-based visibility | Enforced, but departments are free text on the employee (no managed list) |
| Email alerts, invitations, password reset | No email delivery and no reset flow |
| Bulk import/export, PDF/Excel reports | Not built (`PRODUCT_DOCUMENTATION.md` §3 #28, #33) |
| 2FA / SSO | Planned only |
| A polished web app, unless the frontend is ready | `PRODUCT_DOCUMENTATION.md` §10 lists the frontend as *In Progress*. Dealership owners will not judge the product from Swagger |

### 3.5 15-minute demo script

Precondition: the frontend is running and a **demo dataset** exists. V2 seeds no vehicles, so build a seeder first (Phase 0): two branches, about 40 cars and 15 motorcycles across them, 30 clients, 25 inquiries in mixed states, 5 reservations, 10 sales with ledger rows, and tasks and events for this week. Use the seeded accounts (`docs/rbac/README.md` §4), with branch scopes added to the sales and store accounts.

| Min | Log in as | Show | Message |
|-----|-----------|------|---------|
| 0–2 | `superadmin@` (as **Owner**) | Admin dashboard: stock by branch, stock value, sales this month, recent activity | "Your whole business on one screen." |
| 2–5 | `store@` (STORE_MANAGER scoped to Branch A) | Branch A inventory only. Add a car with photos. Move a car to Branch B and see the capacity check | "Every vehicle has a location and a history." |
| 5–8 | `sales.manager@` (SALES + ASSIGNMENT) | Own inquiry queue sorted by AI score. Open a Hot lead, see the signal breakdown and similar vehicles, reserve one | "Your reps work the right leads first, and nothing gets double-sold." |
| 8–10 | `inspector@` | Complete an inspection with photos on that car | "Condition is recorded before price is agreed." |
| 10–12 | `sales.manager@` → `finance@` | Convert the reservation to a sale. Finance sees the ledger entry and the finance dashboard | "Sale and cash are tied together automatically." |
| 12–14 | `superadmin@` | Employees → give a new rep Branch B only. Show the audit log entry for that change, and what Branch A data the rep can no longer see | "You decide who sees what, and every change is logged." |
| 14–15 | — | Onboarding: "We set up your branches and staff and import your stock in a week" | Close on a pilot |

### 3.6 Packaging ideas

Set prices after the design partner; the table is about structure only.

| Tier | Branches | Seats | Modules | Notes |
|------|----------|-------|---------|-------|
| **Starter** | 1 | up to 5 | Inventory (cars + motorcycles), clients, inquiries, reservations, sales, tasks, events, dashboards | No scopes needed at one branch |
| **Growth** | up to 5 | up to 25 | + location scoping, record ACLs, finance ledger, audit log, AI lead scoring | The main multi-branch tier |
| **Group** | unlimited | 25+ (per-seat) | + AI recommendations, data export, priority support, optional dedicated database | Annual contract |
| Add-ons | | | Extra branch, extra seats, assisted data import, training | One-off onboarding fee covers import + training |

Enforce limits with a `plans` table and feature flags (Section 9). Count a "seat" as an `ACTIVE` employee and a "branch" as a storage location.

---

## 4. Gap analysis: one dealership vs. many

| # | Capability | Today | Needed for many organisations | Phase |
|---|-----------|-------|-------------------------------|:-----:|
| 1 | Organisation entity | None | `organisations` + `organisation_settings` | 1 |
| 2 | Tenant isolation of tables | None. All rows share one keyspace | `organisation_id` on every business table (about 25 tables, Section 9.2) | 1 |
| 3 | Tenant isolation of queries | Only data scopes, which are *within* a dealership | Hibernate `@TenantId` on every tenant entity, tenant check on native queries, 404 on cross-tenant IDs | 1 |
| 4 | Tenant in the auth token | `sub`, `email` only | `org` and `typ` (org/platform) claims, validated against the loaded employee | 1 |
| 5 | Platform vs organisation admin | One `SUPER_ADMIN` sees all | Platform users outside orgs. `SUPER_ADMIN` becomes org Owner | 1–2 |
| 6 | Privilege-escalation guard | ADMIN can grant SUPER_ADMIN and edit own scopes | Only Owner grants Owner/Admin. Nobody edits their own roles or scopes. Grants can't exceed the grantor's scope | **0** |
| 7 | Onboarding (assisted / self-service) | None | Provisioning API, owner invitation, setup wizard, go-live checklist | 2 |
| 8 | Invitations | None (admin sets passwords) | Invitation tokens, set-password link, expiry, resend, revoke, bulk CSV | 0–2 |
| 9 | Email delivery | Not implemented (EMAIL topic has no consumer) | SMTP/provider sender, transactional templates, per-org sender name | **0** |
| 10 | Password reset, token revocation | **Done** (V28 `employees.token_version`, V40 `password_reset_tokens`; invitations use the same table) | Forgot/reset flow; `token_version` on employee checked by the JWT filter | **0** |
| 11 | Plans, seats, feature flags | None | `plans`, `subscriptions`, `organisation_features`; limit checks on create employee/location/vehicle | 3 |
| 12 | Billing | None | Manual invoicing first, then a payment provider (Stripe or a local gateway) | 3 |
| 13 | Per-tenant settings and branding | None | Timezone, currency, locale, logo, legal name, tax ID, fiscal year | 2 |
| 14 | Data import | None | CSV templates + dry-run + commit for cars, motorcycles, clients, employees | 0 (basic) / 2 |
| 15 | Cache isolation | Dashboard keys = `employeeId`. Eviction clears all dashboards | Keys prefixed `org:{id}:`, eviction per organisation | 1 |
| 16 | Kafka / SSE / Redis pub-sub | Messages keyed by recipient only | `organisationId` on every message; consumers set tenant context before touching the DB | 1 |
| 17 | Schedulers | Run once over all data | Loop over active organisations, setting the tenant context for each | 1 |
| 18 | File storage | Local disk `uploads/<type>/`. S3 not implemented | Per-org prefix `org-{id}/<type>/`. Real S3 (or a persistent volume) before any hosted customer | 0 (storage) / 1 (prefix) |
| 19 | AI service | Reads MySQL directly, no tenant parameter | Pass `organisationId`. AI filters every query by it. Decide on pooled model training (Section 12) | 1 |
| 20 | Unique constraints | Global VIN, registration, client email | `(organisation_id, …)` composite keys | 1 |
| 21 | Audit separation | One `audit_logs` table | `organisation_id` on audit rows. Separate `platform_audit_logs` | 1–2 |
| 22 | Support access | You are SUPER_ADMIN inside the only "tenant" | Time-boxed support sessions with org consent, read-only by default, fully audited | 4 |
| 23 | Offboarding / export | None | Per-org export (CSV/JSON + files), suspend, scheduled purge | 4 |
| 24 | Demo/seed data | Demo accounts in versioned migrations run in prod | Move to a dev-only Flyway location. Bootstrap the first platform user from env | **0** |
| 25 | Operational safety | `flyway.clean-disabled=false` in prod | `true` in prod. Per-org backups and restore procedure | **0** |
| 26 | Permission-based authorization | Not enforced | Needed only if you want custom roles (Phase 5) | 5 |
| 27 | Reference data | `car_models`, `motorcycle_models`, `permissions` are global | Stay global (shared catalogue). Org-private additions later | — |
| 28 | Rate limiting | None | Per-org and per-IP limits on auth and import endpoints | 4 |

---

## 5. Role model for a SaaS

### 5.1 Two layers

```mermaid
flowchart TB
    subgraph PLATFORM["Platform layer (WheelShift staff, no organisation)"]
        PO["PLATFORM_OWNER<br/>(you)"]
        PS["PLATFORM_SUPPORT<br/>(future staff)"]
    end

    subgraph ORG["Organisation layer (one per dealership)"]
        OW["OWNER<br/>(today: SUPER_ADMIN)"]
        AD["ADMIN<br/>(org or branch admin, scoped)"]
        SA["SALES"]
        IN["INSPECTOR"]
        FI["FINANCE"]
        SM["STORE_MANAGER"]
    end

    PO -- "provision / suspend / plans" --> ORG
    PO -. "support session<br/>(org consent, time-boxed, audited)" .-> OW
    PS -. "support session (read-only default)" .-> ORG
    OW -- "manages admins, roles, scopes, settings" --> AD
    AD -- "invites & scopes staff<br/>(within own scope)" --> SA & IN & FI & SM
```

| Layer | Role | Who | Can | Cannot |
|-------|------|-----|-----|--------|
| Platform | `PLATFORM_OWNER` | You | Create/suspend/offboard orgs, change plans, view usage, request support sessions, post announcements, manage platform users | Read or write org business data except inside an approved support session |
| Platform | `PLATFORM_SUPPORT` | Future staff | List orgs, view health/usage, request read-only support sessions | Change plans, suspend, or use full-access sessions |
| Org | `OWNER` | Dealership owner (one or more) | Everything in their org. Not scope-restricted. Manage admins, settings, billing contact, approve support access, export data | See other orgs, change their plan limits |
| Org | `ADMIN` | GM / branch manager | Manage employees, inventory, leads, sales **within their scopes**. Invite staff into their own branches | Grant OWNER or ADMIN, edit own roles/scopes, grant scope beyond their own |
| Org | `SALES`, `INSPECTOR`, `FINANCE`, `STORE_MANAGER` | Staff | As today (`docs/rbac/README.md` §4–5) | — |

### 5.2 How to get there with the least code change

1. **Keep the `SUPER_ADMIN` enum value and present it as "Owner".** It already appears in every `@PreAuthorize` and bypasses scopes. Within an organisation that is exactly the Owner's behaviour. Renaming it touches every controller. Do that later, if at all, with a migration and a search-and-replace.
2. **Put platform users in their own table (`platform_users`), not in `employees`.** Platform tokens carry `typ=platform` and can call only `/api/v1/platform/**`. Org endpoints reject them. Separating them this way means no shortcut such as "SUPER_ADMIN sees all orgs" exists to leak through.
3. **Roles stay global system rows** (`organisation_id IS NULL`), shared by every org. Org-specific custom roles only make sense once endpoints check permissions (Phase 5). Until then, a custom role would be a label with no effect.
4. **Fix the escalation guards first (Phase 0).** These matter on a single-dealer instance too:
   - Only an Owner may assign or remove `SUPER_ADMIN`/`ADMIN`.
   - Nobody may change their own roles, scopes or custom permissions.
   - An `ADMIN` with LOCATION INCLUDE scopes may only create or edit employees whose LOCATION scopes are a subset of their own ("can't grant what you don't have").
   - `LAST_SUPER_ADMIN` becomes "last Owner *in this organisation*".
5. **Validate scope values against the org.** `scope_value` is a string location ID. When a scope is written, check that the location exists *in the caller's organisation*. Do the same for ACL `resource_id` and `subject_id`.

### 5.3 Mapping existing RBAC onto an organisation

| Building block | Lives in | Org-level behaviour |
|----------------|----------|---------------------|
| Role (6 fixed) | Global | Assigned per employee. The employee row carries `organisation_id` |
| Permission (48) | Global catalogue | Platform-managed. Orgs can't create permissions (today `SUPER_ADMIN` can) |
| Custom employee permission | Org (`employee_permissions.organisation_id`) | Owner-granted. Mostly cosmetic until permission gating exists, so don't pitch it |
| Data scope LOCATION | Org | Values = storage location IDs **of that org** |
| Data scope ASSIGNMENT | Org | `OWN` limits to assigned inquiries/tasks |
| Data scope DEPARTMENT | Org | Hide in the UI until something enforces it. If kept, back it with a `departments` table so values aren't free text |
| Record ACL | Org (`resource_acl.organisation_id`) | Subjects and resources must be in the same org |

### 5.4 Role templates and scope presets

A **template** is a bundle of roles and a scope preset, applied when inviting or editing an employee. Templates are data, not new roles, so they work with the fixed enum. Placeholders like `{branch}` are filled in by whoever applies the template.

| Template | Roles | Scopes | Notes |
|----------|-------|--------|-------|
| Owner | `SUPER_ADMIN` | none | Owner-only grant |
| General manager | `ADMIN` | none | Sees all branches |
| Branch manager | `ADMIN` | LOCATION INCLUDE `{branch}` | Can invite staff into `{branch}` only |
| Regional manager | `ADMIN` | LOCATION INCLUDE `{b1,b2,…}` | Multiple INCLUDE rows |
| Branch sales rep | `SALES` | LOCATION INCLUDE `{branch}`, ASSIGNMENT INCLUDE `OWN` | Sees own leads/tasks, branch stock |
| Senior sales (branch) | `SALES` | LOCATION INCLUDE `{branch}` | Sees all branch leads |
| Inspector (all branches) | `INSPECTOR` | none | Mobile inspector |
| Inspector (branch) | `INSPECTOR` | LOCATION INCLUDE `{branch}` | |
| Finance (all branches) | `FINANCE` | none | Typical |
| Yard manager | `STORE_MANAGER` | LOCATION INCLUDE `{yard}` | |
| Sales + yard (small branch) | `SALES`, `STORE_MANAGER` | LOCATION INCLUDE `{branch}` | Multiple roles are already supported |

**Caveat to state in the pitch:** a template is only as strong as the scope coverage behind it. Every module, statistic and dashboard now follows the scopes, so a "Branch sales rep" sees only their branch's vehicles and the sales, reservations, ledger rows and dashboard totals tied to them. Clients are shared across branches by design (a client can buy anywhere); under an ASSIGNMENT scope a rep sees only their own clients plus new, unclaimed ones.

---

## 6. Tenancy architecture

### 6.1 Options

| Criterion | A. Shared DB + `organisation_id` | B. Schema (MySQL database) per tenant | C. Database server per tenant |
|-----------|---------------------------------|----------------------------------------|-------------------------------|
| Isolation | Logical. Relies on app code plus tests | Strong. A query can't cross schemas without an explicit name | Strongest |
| Infra cost per tenant | ~0 | Low | High (instance, backups, monitoring each) |
| Flyway migrations | One run | One run **per schema**. Failures leave tenants on different versions | Same as B, plus connection management |
| Cross-tenant reporting (your usage stats) | One SQL query | Union over schemas or ETL | ETL |
| Noisy neighbours | Possible. Mitigate with indexes leading on `organisation_id`, limits and rate limiting | Shared server, so still possible | None |
| Connection pools | One | One pool with schema switching, or pool per tenant | Pool per tenant |
| Redis/Kafka/files | Prefix by org | Prefix by org | Can be separate |
| Hibernate support | `@TenantId` (discriminator), built in since Hibernate 6 | `MultiTenantConnectionProvider` (SCHEMA) | Same (DATABASE) |
| Onboarding a tenant | Insert a row | Create schema + migrate | Provision server |
| Fit for a solo developer | **Best** | Workable at <50 tenants, painful later | Only for paid enterprise deals |
| Data export/delete per tenant | Query by `organisation_id` (needs care with all tables) | `mysqldump` one schema | Trivial |

### 6.2 Recommendation

**Option A (shared database, `organisation_id` on every business table)**, plus two escape hatches:

1. **Dedicated instance** (a whole separate deployment) for the first design partner (Phase 0) and for any customer who demands it. It needs no code change, only infrastructure and an onboarding runbook.
2. **Dedicated database for large groups later** (Phase 5): `organisations.db_route` selects a DataSource through Spring's `AbstractRoutingDataSource`. Because the schema is identical, an org can be moved by copying its rows (or its dump in a dedicated instance). Don't build this until a customer pays for it.

### 6.3 Making leaks hard

Each layer below assumes the layers before it will eventually have a bug.

| # | Control | How |
|---|---------|-----|
| 1 | **Tenant comes from the server, not the client** | `JwtAuthenticationFilter` already loads the employee per request. Take `organisationId` from that row. Require the JWT `org` claim to match, and reject the request (401 `INVALID_TOKEN`) if it doesn't. Never accept an org ID from a header or body on org endpoints |
| 2 | **Request-scoped `TenantContext`** | A `ThreadLocal<Long>` (or `ScopedValue`), set in the filter after authentication and cleared in `finally`. It also holds a `platform` flag for support sessions |
| 3 | **Suspended orgs are blocked** | The filter checks the org status (cached for 60 s). `SUSPENDED` → 403 `ORGANISATION_SUSPENDED`, `OFFBOARDED` → 401 |
| 4 | **Hibernate `@TenantId`** on an `organisationId` field in a new `TenantScopedEntity` superclass (extends `BaseEntity`). Plus `CurrentTenantIdentifierResolver` reading `TenantContext` | Hibernate sets the value on insert and adds `organisation_id = ?` to HQL/JPQL/Criteria queries. **Prove with a test** that `findById` of another org's row returns empty in Hibernate 7. Don't assume it |
| 5 | **No unguarded native queries** | ArchUnit rule: `@Query(nativeQuery = true)` is forbidden outside an allowlist. Each allowlisted query must include `organisation_id = :orgId` |
| 6 | **Writes of foreign keys are checked** | Loading a related entity by ID through tenant-filtered repositories fails for another org's ID, so linking to it is impossible. For string references (scope values, ACL IDs), validate explicitly |
| 7 | **Database safety net** | MySQL has no row-level security. Use **composite foreign keys** `(organisation_id, x_id) → parent(organisation_id, id)` on key relations (cars→storage_locations, inquiries→clients, sales→cars/clients, reservations, financial_transactions, employee_roles). Then even a bug can't link across orgs. Add a nightly "cross-tenant reference" check query that alerts on any row whose parent has a different org |
| 8 | **Natural keys are tenant-scoped** | `(organisation_id, vin_number)`, `(organisation_id, registration_number)`, `(organisation_id, email)` on clients. Otherwise a "VIN already exists" error leaks another dealer's stock |
| 9 | **Cross-tenant IDs answer 404, not 403** | Doesn't reveal that the record exists |
| 10 | **Cache keys carry the tenant** | `CacheManager` key prefix `org:{id}:`. `DashboardCacheEvictionAspect` evicts only the current org's keys |
| 11 | **Async work carries the tenant** | `NotificationJobMessage` and every Kafka/Redis pub-sub message gets `organisationId`. Consumers set `TenantContext` before any DB call. Wrap `@Async` executors with a `TaskDecorator` that copies the context |
| 12 | **Schedulers are tenant-aware** | Each scheduler iterates `organisations WHERE status='ACTIVE'` and runs its body inside `TenantContext.runAs(orgId, …)` |
| 13 | **Files are prefixed** | `org-{id}/<type>/<file>`. File download checks that `file_metadata.organisation_id` matches. Signed URLs include the org |
| 14 | **AI service is tenant-aware** | Every call sends `organisationId`. The AI service filters every query by it (it reads MySQL directly, so Hibernate can't protect it). Similar-vehicle results must come only from the caller's org |
| 15 | **Isolation test suite** | See Section 10.1. It runs in CI and blocks merges |
| 16 | **ArchUnit rules** | Every `@Entity` either extends `TenantScopedEntity` or is on an explicit global allowlist (`Permission`, `Role`, `CarModel`, `MotorcycleModel`, `NotificationProvider`, `NotificationTemplate`, platform tables) |

---

## 7. Onboarding flow

### 7.1 Lifecycle state machine

```mermaid
stateDiagram-v2
    [*] --> PROVISIONED: platform admin creates org<br/>(or trial signup verified)
    PROVISIONED --> OWNER_INVITED: owner invitation sent
    OWNER_INVITED --> OWNER_INVITED: resend / re-invite
    OWNER_INVITED --> SETUP_IN_PROGRESS: owner accepts, sets password
    SETUP_IN_PROGRESS --> ACTIVE: go-live checklist passed
    ACTIVE --> SUSPENDED: non-payment / abuse / owner request
    SUSPENDED --> ACTIVE: reactivated
    ACTIVE --> OFFBOARDING: contract ended
    SUSPENDED --> OFFBOARDING: contract ended
    OFFBOARDING --> OFFBOARDED: export delivered, logins disabled
    OFFBOARDED --> [*]: purge after retention period
```

Keep **lifecycle status** (above) separate from **subscription status** (`TRIALING`, `ACTIVE`, `PAST_DUE`, `CANCELLED`). A trial org can be `ACTIVE` in lifecycle and `TRIALING` in subscription. An expired trial moves to `SUSPENDED`.

| State | Logins | Data | Who moves it on |
|-------|--------|------|-----------------|
| PROVISIONED | none | org row, settings, onboarding steps | Platform |
| OWNER_INVITED | none | + invitation | Owner (accepts) |
| SETUP_IN_PROGRESS | Owner/admins and invited staff | Being populated | Owner (go-live) |
| ACTIVE | all | live | Platform (suspend/offboard) |
| SUSPENDED | blocked (403 `ORGANISATION_SUSPENDED`). Owner may log in to export (decision) | retained | Platform |
| OFFBOARDING | Owner read-only | export job runs | Platform |
| OFFBOARDED | none | retained N days, then purged | Scheduled purge |

### 7.2 Steps

Paths use three prefixes: `/api/v1/platform/**` (platform token), `/api/v1/public/**` (no auth, rate-limited), `/api/v1/org/**` (org token). Existing endpoints are reused wherever possible.

#### Step 0 — Deal signed or trial signup

| | |
|---|---|
| **Who** | You (assisted). Later the prospect, through self-signup |
| **Screens** | Public signup form: company, name, email, phone, country, number of branches |
| **API** | `POST /api/v1/public/signups` `{companyName, contactName, email, phone, country, branchCount}` → `202 {signupId}`. A verification email is sent. `POST /api/v1/public/signups/{id}/verify` `{token}` → creates the org (state PROVISIONED, subscription TRIALING) and an owner invitation |
| **Data** | `signups` (or straight into `organisations` with status `PENDING_VERIFICATION`) |
| **Note** | Ship assisted onboarding first. Self-signup adds spam, abuse and support load you don't need before ~10 customers |

#### Step 1 — Platform admin provisions the organisation

| | |
|---|---|
| **Who** | Platform owner |
| **Screens** | Console → Organisations → New: name, slug, country, timezone, currency, plan, seat/branch limits, owner name + email, "load demo data" toggle (for trials) |
| **API** | `POST /api/v1/platform/organisations` `{name, slug, country, timezone, currency, locale, planCode, seatLimit, branchLimit, owner:{name, email}, seedDemoData:false}` → `201 {id, slug, status:"OWNER_INVITED", ownerInvitation:{id, expiresAt}}` |
| **Data** | `organisations`, `organisation_settings` (defaults), `subscriptions`, `onboarding_progress` (one row per step, `PENDING`), `invitations` (owner, roles `[SUPER_ADMIN]`), `platform_audit_logs` |

#### Step 2 — Owner accepts the invitation

| | |
|---|---|
| **Who** | Dealership owner |
| **Screens** | Email "You've been invited to WheelShift Pro by …" → Accept page (org name, email pre-filled, name, password ×2, terms checkbox) |
| **API** | `GET /api/v1/public/invitations/{token}` → `{organisationName, email, name, roles, expiresAt}` (404 if expired, used or revoked). `POST /api/v1/public/invitations/{token}/accept` `{name, password, acceptTerms:true}` → `200 {accessToken, expiresIn, organisation:{id, name, status}}` |
| **Data** | `employees` row (org-scoped, `ACTIVE`), `employee_roles`, the invitation marked `ACCEPTED`. Org → `SETUP_IN_PROGRESS` |
| **Rules** | Token: 32 random bytes, stored as SHA-256, single use, 7-day expiry. Password policy from Section 10.4 |

#### Step 3 — Setup wizard: company profile

| | |
|---|---|
| **Who** | Owner |
| **Screens** | Wizard page 1: legal name, display name, logo, address, tax/registration number, timezone, currency, fiscal-year start, locale |
| **API** | `GET /api/v1/org/onboarding` → `{status, steps:[{key:"PROFILE", status:"PENDING"}, …], percentComplete}`. `GET/PUT /api/v1/org/settings` `{legalName, displayName, logoFileId, address, taxId, timezone, currency, locale, fiscalYearStartMonth}`. Logo via the existing `POST /api/v1/files` |
| **Data** | `organisation_settings`; `onboarding_progress[PROFILE]=DONE` |

#### Step 4 — Branches (storage locations)

| | |
|---|---|
| **Who** | Owner |
| **Screens** | "Your branches and yards": add a name, address, contact and capacity for each. The plan's branch limit is shown |
| **API** | Existing `POST /api/v1/storage-locations` (now org-scoped and checked against `branchLimit` → 409 `PLAN_LIMIT_BRANCHES`). `PUT /api/v1/org/onboarding/steps/BRANCHES` `{status:"DONE"}` |
| **Data** | `storage_locations` |
| **Note** | Phase 1 treats "branch = storage location". If a branch has several yards, add a `branch_id` grouping later (Section 12) |

#### Step 5 — Departments (optional)

| | |
|---|---|
| **Who** | Owner |
| **Screens** | A simple list (Sales, Service, Finance, Management). Skippable |
| **API** | `GET/POST/DELETE /api/v1/org/departments` `{name}` |
| **Data** | `departments`. `employees.department` is validated against it |
| **Note** | DEPARTMENT scope is enforced, but department names are free text: pick them from a fixed list in the wizard so a typo doesn't hide records |

#### Step 6 — Roles from templates

| | |
|---|---|
| **Who** | Owner |
| **Screens** | "How is your team organised?" Pick the templates you'll use (Section 5.4) and preview what each sees |
| **API** | `GET /api/v1/org/role-templates` → `[{key:"BRANCH_SALES_REP", name, roles:["SALES"], scopePreset:[{type:"LOCATION", effect:"INCLUDE", value:"{branch}"}, {type:"ASSIGNMENT", effect:"INCLUDE", value:"OWN"}], description}]`. `PUT /api/v1/org/role-templates/enabled` `{keys:[…]}` |
| **Data** | `organisation_role_templates` (enabled template keys; custom templates later) |

#### Step 7 — Invite employees (single and CSV)

| | |
|---|---|
| **Who** | Owner, or an Admin within their scope |
| **Screens** | Invite form: name, email, position, template + branch(es) **or** explicit roles + scopes. Bulk tab: download a CSV template, upload, preview row errors, confirm. Pending invitations list with resend and revoke |
| **API** | `POST /api/v1/org/invitations` `{email, name, position, departmentId?, templateKey?, templateParams:{branch:[12]}, roles?:["SALES"], scopes?:[{type, value, effect}]}` → `201 {id, status:"PENDING", expiresAt}`. `POST /api/v1/org/invitations/bulk?dryRun=true` (multipart CSV `email,name,position,template,branches`) → `{valid:n, errors:[{row, field, message}]}`; `dryRun=false` creates them. `GET /api/v1/org/invitations?status=PENDING`. `POST /api/v1/org/invitations/{id}/resend`. `DELETE /api/v1/org/invitations/{id}` |
| **Data** | `invitations` (roles + scopes stored on the invitation and applied on accept) |
| **Rules** | Seat limit checked on accept (409 `PLAN_LIMIT_SEATS`). An Admin's invitation scopes must be a subset of their own. Only the Owner can invite Owner/Admin. Email must not already be an employee anywhere while employee email stays globally unique (Section 12) |

#### Step 8 — Assign or adjust roles and scopes

| | |
|---|---|
| **Who** | Owner / Admin |
| **Screens** | Employee detail → Access tab: roles, scopes, ACL exceptions, effective-access preview ("This person can see: 2 branches, own leads only") |
| **API** | Existing `POST/DELETE /api/v1/rbac/employees/{id}/roles/{roleId}`, `POST/PUT/DELETE /api/v1/rbac/employees/{id}/scopes…`, `/api/v1/rbac/acl/**`, all org-scoped and guarded (Section 5.2). New: `POST /api/v1/org/employees/{id}/apply-template` `{templateKey, templateParams}`. `GET /api/v1/org/employees/{id}/effective-access` |
| **Data** | `employee_roles`, `employee_data_scopes`, `resource_acl`, audit rows (CRITICAL) |

#### Step 9 — Import inventory and clients

| | |
|---|---|
| **Who** | Owner/Admin, or you as a paid assisted service |
| **Screens** | Import centre: choose type → download template → upload → mapping and validation preview → commit → result report (downloadable error CSV) |
| **API** | `GET /api/v1/org/imports/templates/{type}` (type = `CARS`, `MOTORCYCLES`, `CLIENTS`, `EMPLOYEES`) → CSV. `POST /api/v1/org/imports` (multipart `file`, `type`) → `202 {importId, status:"VALIDATING"}`. `GET /api/v1/org/imports/{id}` → `{status:"VALIDATED", totalRows, validRows, errors:[{row, column, message}]}`. `POST /api/v1/org/imports/{id}/commit` → `202`. `GET /api/v1/org/imports/{id}/errors.csv` |
| **Data** | `data_import_jobs`, then `cars`/`motorcycles`/`clients`, with model lookups against the global `car_models`/`motorcycle_models` and the location by branch name |
| **Rules** | Validate VIN format, uniqueness within the org, that the model exists (or auto-create a model request), that the location exists, and capacity. Commit in batches of 500, one transaction per batch, idempotent per row (`external_ref`). Imports are audited. Writes don't fire per-row notifications |

#### Step 10 — Notification preferences

| | |
|---|---|
| **Who** | Owner |
| **Screens** | Org defaults per event type (in-app on/off, digest frequency; email once delivery exists) |
| **API** | `GET/PUT /api/v1/org/notification-defaults` `{eventType: {inApp, email, frequency}}`. Employees keep the existing `/api/v1/notifications/preferences` overrides |
| **Data** | `organisation_settings.notification_defaults_json`, copied into `notification_preferences` for new employees |

#### Step 11 — Go-live checklist

| | |
|---|---|
| **Who** | Owner (and you, on a call) |
| **Screens** | Checklist with status per item and a "Go live" button |
| **API** | `GET /api/v1/org/go-live-check` → `{ready:false, items:[{key:"PROFILE", ok:true}, {key:"BRANCHES", ok:true, detail:"2 branches"}, {key:"SECOND_ADMIN", ok:false, detail:"Add a second Owner or Admin"}, …]}`. `POST /api/v1/org/go-live` → 409 `GO_LIVE_CHECK_FAILED` with the failing items, otherwise → `ACTIVE` |
| **Checks** | Profile complete. At least one branch. At least one vehicle. At least two people who can administer. Every invited employee has at least one role. Every scoped employee's scope values point at existing branches. Owner has MFA (once available). Demo data removed if it was loaded |

#### Step 12 — First-week health check

| | |
|---|---|
| **Who** | You (platform), with a call to the Owner on day 7 |
| **Screens** | Console → Org → Health tab |
| **API** | `GET /api/v1/platform/organisations/{id}/health` → `{activeEmployees, invitesPending, loginsLast7d:{byEmployee}, vehiclesAdded, inquiriesCreated, inquiriesUnassigned, reservationsExpired, salesRecorded, errors5xxLast7d, lastActivityAt}` |
| **Use** | Spot staff who never logged in, unassigned leads and unused modules, then fix them on the call |

### 7.3 Onboarding progress data

`onboarding_progress(organisation_id, step_key, status, completed_by, completed_at)`, where `step_key ∈ {PROFILE, BRANCHES, DEPARTMENTS, ROLE_TEMPLATES, INVITE_STAFF, ACCESS_REVIEW, IMPORT_INVENTORY, IMPORT_CLIENTS, NOTIFICATIONS, GO_LIVE}` and `status ∈ {PENDING, DONE, SKIPPED}`. The wizard reads it to resume where the owner left off. The platform console reads it to see who is stuck.

---

## 8. Platform admin console

| Area | Features | Endpoints (sketch) |
|------|----------|--------------------|
| **Sign-in** | Separate login, MFA mandatory, short sessions (1 h) | `POST /api/v1/platform/auth/login`, `POST /api/v1/platform/auth/mfa/verify` |
| **Organisations** | List and filter by status/plan/created, search; detail page | `GET /api/v1/platform/organisations?status=&plan=&q=&page=`, `GET /…/{id}` |
| **Provision** | Create org + owner invite, resend invite, change owner email (before acceptance) | `POST /…/organisations`, `POST /…/{id}/owner-invitation/resend` |
| **Plans and limits** | Change plan, seat/branch limits, feature overrides, trial end | `PUT /…/{id}/subscription` `{planCode, seatLimit, branchLimit, trialEndsAt}`, `PUT /…/{id}/features` `{feature: bool}` |
| **Usage** | Seats used/limit, branches, vehicles, storage MB, AI calls, logins/7d | `GET /…/{id}/usage`, `GET /api/v1/platform/usage/summary` |
| **Lifecycle** | Suspend (reason), reactivate, start offboarding (export first), purge after retention | `POST /…/{id}/suspend` `{reason}`, `/reactivate`, `/offboard`, `DELETE /…/{id}` (only from `OFFBOARDED` after retention; typed confirmation) |
| **Support access** | Request a session (reason, duration ≤ 4 h, READ_ONLY or FULL). The Owner approves in-app. You get an org-scoped token marked `act=platform_user:{id}`. A banner shows in the org's UI. Every request is logged | `POST /…/{id}/support-sessions` `{reason, accessLevel, minutes}` → `PENDING_CONSENT`. Org: `GET /api/v1/org/support-sessions`, `POST /api/v1/org/support-sessions/{sid}/approve|deny`. Platform: `POST /api/v1/platform/support-sessions/{sid}/token`, `POST /…/{sid}/end` |
| **Break-glass** | Access without consent, only for a legal or security incident. Needs a typed reason, notifies the Owner afterwards, and is flagged in the audit log | `POST /…/{id}/support-sessions` `{breakGlass:true, reason}` |
| **Announcements** | Banner or in-app notification to all orgs, or to orgs on a given plan | `POST /api/v1/platform/announcements` `{title, body, severity, audience:{plans:[…]}, startsAt, endsAt}` |
| **Health** | App/DB/Redis/Kafka/AI status, error rates per org, slow queries per org, scheduler last runs | `GET /api/v1/platform/health`, `/actuator/**` (platform-only; today `management.endpoint.health.roles=SUPER_ADMIN`) |
| **Audit** | Every platform action and every support-session request | `GET /api/v1/platform/audit-logs?organisationId=&actor=` |
| **Platform users** | Add a support user, reset MFA, deactivate | `POST/GET/PUT /api/v1/platform/users` |

Impersonation tokens: `typ=org`, `org={id}`, `sub` = a synthetic support principal (not an employee row), `act={platformUserId}`, `sid={supportSessionId}`, `exp` = session end. READ_ONLY sessions are blocked from non-GET methods in the filter. Org audit rows show "WheelShift Support (session #n)".

---

## 9. Data model and migrations

### 9.1 New tables

| Table | Key columns | Purpose |
|-------|-------------|---------|
| `organisations` | `id`, `slug` (unique), `name`, `status`, `country`, `timezone`, `currency`, `locale`, `db_route` (null = shared), `activated_at`, `suspended_at`, `suspension_reason`, `offboarded_at`, `purge_after` | Tenant root |
| `organisation_settings` | `organisation_id` (PK/FK), `legal_name`, `display_name`, `logo_file_id`, `address`, `tax_id`, `fiscal_year_start_month`, `notification_defaults_json`, `settings_json` | Profile/branding |
| `plans` | `code` (PK), `name`, `seat_limit`, `branch_limit`, `vehicle_limit`, `features_json`, `active` | Packaging |
| `subscriptions` | `id`, `organisation_id`, `plan_code`, `status`, `seat_limit`, `branch_limit` (overrides), `trial_ends_at`, `current_period_end`, `billing_provider`, `external_ref` | Commercial state |
| `organisation_features` | `organisation_id`, `feature_key`, `enabled` (unique pair) | Feature flags / overrides |
| `platform_users` | `id`, `email` (unique), `name`, `password_hash`, `role`, `mfa_secret_enc`, `status`, `last_login` | You and support staff |
| `platform_audit_logs` | `id`, `platform_user_id`, `organisation_id` (null), `action`, `details`, `ip`, `created_at` | Platform audit |
| `invitations` | `id`, `organisation_id`, `email`, `name`, `token_hash` (unique), `roles_json`, `scopes_json`, `template_key`, `invited_by_employee_id`, `invited_by_platform_user_id`, `status`, `expires_at`, `accepted_employee_id` | Invites |
| `auth_tokens` | `id`, `employee_id`, `type` (`PASSWORD_RESET`, `EMAIL_VERIFY`), `token_hash`, `expires_at`, `used_at` | Reset/verify |
| `onboarding_progress` | `organisation_id`, `step_key`, `status`, `completed_by`, `completed_at` (unique pair) | Wizard state |
| `role_templates` | `key` (PK), `name`, `description`, `roles_json`, `scope_preset_json`, `system` | Global templates |
| `organisation_role_templates` | `organisation_id`, `template_key`, `enabled` | Which templates an org uses |
| `departments` | `id`, `organisation_id`, `name` (unique per org) | Optional (Section 12) |
| `data_import_jobs` | `id`, `organisation_id`, `type`, `status`, `file_id`, `total_rows`, `valid_rows`, `error_rows`, `errors_json`, `created_by`, `committed_at` | Imports |
| `data_export_jobs` | `id`, `organisation_id`, `status`, `file_id`, `requested_by`, `expires_at` | Exports/offboarding |
| `support_sessions` | `id`, `organisation_id`, `platform_user_id`, `reason`, `access_level`, `break_glass`, `status`, `approved_by_employee_id`, `starts_at`, `ends_at` | Support access |
| `announcements` | `id`, `title`, `body`, `severity`, `audience_json`, `starts_at`, `ends_at` | Global notices |

Employee changes: `employees.organisation_id`, `employees.token_version INT NOT NULL DEFAULT 0` (**already there since V28**). The JWT carries `ver`, and the filter rejects tokens with an older version, which gives revocation on deactivation, password change and role change. Later, `employees.mfa_secret_enc`.

### 9.2 Adding `organisation_id` to existing tables

| Gets `organisation_id NOT NULL` | Stays global |
|---------------------------------|--------------|
| `employees`, `employee_roles`, `employee_permissions`, `employee_data_scopes`, `resource_acl` | `permissions`, `role_permissions` |
| `storage_locations`, `cars`, `car_inspections`, `car_movements` | `roles` (system rows; add nullable `organisation_id` for future custom roles) |
| `motorcycles`, `motorcycle_inspections`, `motorcycle_movements` | `car_models`, `motorcycle_models` (shared catalogue) |
| `clients`, `inquiries`, `reservations`, `sales`, `financial_transactions` | `notification_providers` |
| `tasks`, `events`, `event_attendees` | `notification_templates` (add nullable `organisation_id` for per-org overrides later) |
| `file_metadata`, `file_access_logs`, `audit_logs` | `shedlock` |
| `notification_events`, `notification_jobs`, `notification_deliveries`, `notification_digests`, `notification_preferences` | |

Child tables (`employee_roles`, `event_attendees`, movements, inspections) could inherit the org from their parent. Add the column anyway: it lets every table use the same filter, makes per-org export/delete a simple `WHERE`, and supports the composite FKs.

### 9.3 Constraint changes

| Table | Today | Becomes |
|-------|-------|---------|
| `cars` | `uk_vin_number (vin_number)`, `uk_registration_number (registration_number)` | `(organisation_id, vin_number)`, `(organisation_id, registration_number)` |
| `motorcycles` | `vin_number UNIQUE`, `registration_number UNIQUE` | Same as cars |
| `clients` | `uk_client_email (email)` | `(organisation_id, email)` |
| `employees` | `uk_employee_email (email)` | **Keep global** for now: login needs no org picker (Section 12) |
| `notification_events` | `uk_dedup (dedup_key)` | `(organisation_id, dedup_key)` |
| `file_metadata` | `uk_storage_path` | Unchanged. The path now includes `org-{id}/` |
| `roles` | `uk_role_name (name)` | Unchanged while roles are global. With custom roles: `(organisation_id, name)` plus a rule for NULL (MySQL allows duplicate NULLs in unique keys) |
| `reservations` / `sales` | `uk_reservation_car (car_id)`, `uk_sale_car (car_id)` | No tenant change, because IDs are globally unique. (The reservation constraint has a known bug, `IMPLEMENTATION_STATUS.md`. Fix it separately) |
| Parents of key relations | `PRIMARY KEY (id)` | Add `UNIQUE (organisation_id, id)` so composite FKs can reference it |

**Indexes:** every tenant table gets indexes that lead with `organisation_id`, matching its main list queries, e.g. `cars (organisation_id, status)`, `cars (organisation_id, storage_location_id)`, `inquiries (organisation_id, assigned_employee_id, status)`, `financial_transactions (organisation_id, transaction_date)`, `audit_logs (organisation_id, created_at)`, `notification_jobs (organisation_id, status)`.

### 9.4 Flyway migrations

The numbers below start at V43, but V43–V47 are taken since December 22, 2026: add 5 to each. Renumber at merge time if more migrations land.

| Migration | Content |
|-----------|---------|
| `V43__Create_Organisations.sql` | `organisations`, `organisation_settings`; insert the **default organisation** (`id=1`, slug `default`, status `ACTIVE`) |
| `V44__Create_Platform_Users_And_Audit.sql` | `platform_users`, `platform_audit_logs` (no seeded user; bootstrapped from env, see 9.5) |
| `V45__Create_Plans_Subscriptions_Features.sql` | `plans` (seed Starter/Growth/Group), `subscriptions` (default org → Group), `organisation_features` |
| `V46__Create_Invitations_And_Auth_Tokens.sql` | `invitations`, `auth_tokens` (`employees.token_version` and `password_reset_tokens` already exist: V28, V40) |
| `V47__Create_Onboarding_And_Role_Templates.sql` | `onboarding_progress` (default org: all `DONE`), `role_templates` (seed Section 5.4), `organisation_role_templates` |
| `V48__Add_Organisation_Id_Columns.sql` | `ADD COLUMN organisation_id BIGINT NULL` on every table in 9.2 |
| `V49__Backfill_Organisation_Id.sql` | `UPDATE … SET organisation_id = 1` on each table |
| `V50__Organisation_Id_Not_Null_And_Fks.sql` | `MODIFY … NOT NULL`, FK to `organisations(id)`, `UNIQUE (organisation_id, id)` on parents, composite FKs on key relations |
| `V51__Tenant_Scoped_Unique_Constraints.sql` | Drop and recreate the unique keys from 9.3 |
| `V52__Tenant_Indexes.sql` | Indexes from 9.3 |
| `V53__Create_Departments.sql` | Only if decided (Section 12) |
| `V54__Create_Import_Export_Jobs.sql` | `data_import_jobs`, `data_export_jobs` |
| `V55__Create_Support_Sessions_And_Announcements.sql` | `support_sessions`, `announcements` |

Rollback scripts go in `db/rollbacks/`, which already exists, following the current convention.

### 9.5 Seed data and bootstrap

- **Do not edit V2/V7/V8.** `validate-on-migrate=true` would fail on existing databases. Instead:
  - Add a migration that sets the demo accounts to `INACTIVE` with a random password hash **when a property says production**. Alternatively, delete them as part of the first-customer runbook.
  - Put new demo data in a separate location (`classpath:db/seed-demo`) that is added to `spring.flyway.locations` only in the `dev` profile. A per-org demo seeder can run from the platform console (`seedDemoData:true`) as a Java service, not SQL.
- **First platform user:** created on startup from `PLATFORM_BOOTSTRAP_EMAIL`/`PLATFORM_BOOTSTRAP_PASSWORD` if `platform_users` is empty. It must change its password and enrol MFA on first login.
- **Existing `superadmin@wheelshift.com` (employee 100):** stays as Owner of the default org. Your own platform identity is a new `platform_users` row.
- Set `spring.flyway.clean-disabled=true` in `application-prod.properties`.

---

## 10. Security and compliance

### 10.1 Isolation tests (must pass in CI)

| Test | How |
|------|-----|
| **Endpoint sweep** | Testcontainers MySQL. Create orgs A and B with the same data shape. Enumerate every handler from `RequestMappingHandlerMapping`. As A's Owner, call each `/{id}` route with B's IDs → expect 404. Call each list route → expect no B IDs in the response. New endpoints are covered automatically |
| **Write sweep** | As A, `POST`/`PUT` bodies that reference B's IDs (storageLocationId, clientId, carId, employeeId, scope values, ACL subject/resource) → expect 404/422, and no row created |
| **Repository test** | `findById(B_id)` with tenant A → empty, for every repository |
| **Native queries** | ArchUnit allowlist, plus each allowlisted query has a two-org test |
| **Async** | Publish a notification for B's employee. Confirm A's SSE stream never receives it. Run each scheduler and assert it touches only rows of the org it ran for |
| **Cache** | Load A's dashboard, then B's. Assert the values differ and the Redis keys are prefixed |
| **Files** | A cannot download B's file by `fileId` or signed URL |
| **AI** | Similar-vehicle results for A's car never include B's vehicles (contract test against the AI service) |
| **Platform boundary** | A platform token gets 403 on `/api/v1/org/**` without a support session. An org token gets 403 on `/api/v1/platform/**`. A READ_ONLY support token gets 403 on writes |
| **Escalation** | ADMIN → assign SUPER_ADMIN → 403. ADMIN → edit own scopes → 403. Scoped ADMIN → invite with a wider scope → 403 |

### 10.2 Audit

- `audit_logs` gets `organisation_id`. Org Owners/Admins see only their org (existing `GET /api/v1/audit-logs`, SA/AD).
- Platform actions go to `platform_audit_logs`, which orgs never see except entries about their own org (support sessions, suspension), shown in a "WheelShift access" tab.
- Each support-session request writes to both logs, recording the actor (`platform_user_id`) and the session ID.
- Retention: keep audit rows for at least the contract term plus one year. Exclude them from the user-initiated "delete my data" flow, but include them in the offboarding purge after retention.

### 10.3 Data export and deletion per organisation (GDPR-style)

| Request | Mechanism |
|---------|-----------|
| Owner exports all data | `POST /api/v1/org/exports` → async job writes one CSV per table (filtered by `organisation_id`) plus the files under `org-{id}/`, zipped. Download link valid for 7 days, emailed to the Owner |
| Delete a client (end customer) on request | `DELETE /api/v1/clients/{id}` today. Add an anonymise mode that keeps sales/ledger rows for accounting and strips PII |
| Delete an employee | Deactivate and anonymise (name → "Former employee #id", email → hash). Keep audit references |
| Organisation offboarding | Export → `OFFBOARDED` → purge after retention (e.g. 90 days): delete every tenant row by `organisation_id` in FK order, delete `org-{id}/` files, keep `platform_audit_logs` |
| Data processing terms | A short DPA template stating that you are the processor and the dealership is the controller. Name the sub-processors (hosting, email provider, AI service) and the data location |

### 10.4 Accounts and authentication

| Control | Org Owner/Admin | Other staff | Platform users |
|---------|-----------------|-------------|----------------|
| Password | ≥ 12 chars, not in a breached-password list (local top-N list is fine) | ≥ 10 chars | ≥ 14 chars |
| MFA (TOTP) | Required before go-live once built (Phase 4) | Optional, org can require | **Required from day one** |
| Session | 8 h access token + refresh (later) | Same | 1 h |
| Lockout | 5 failed attempts → 15 min (per account + IP) | Same | Same + alert |
| Revocation | `token_version` bump on deactivate, password or role change | Same | Same |

Also: rate-limit `/api/v1/public/**` and `/api/v1/auth/login`. Rotate `JWT_SECRET` with key IDs (`kid`). Never log invitation or reset tokens.

---

## 11. Phased roadmap

Efforts are for one developer, backend plus minimal frontend screens, and include tests.

| Phase | Scope | Effort | Sell/demo at the end |
|-------|-------|:------:|----------------------|
| **0. Design-partner ready** (single dealership, dedicated instance) | Fix the escalation guards (5.2). Email delivery (SMTP provider, consumer for `notification.jobs.email`). Invitation + set-password + forgot-password. `token_version` revocation. Demo data seeder. Production config (`clean-disabled=true`, demo accounts disabled, real S3 or a persistent volume for files, backups). Basic CSV import for cars, motorcycles and clients. Runbook for standing up an instance | **3–4 wks** | **Sign dealership #1** on its own instance (own DB, Redis, Kafka or a shared broker with its own topics, storage). Sell as a paid pilot with an onboarding fee |
| **1. Tenant foundation** | Migrations V43–V52. `TenantScopedEntity` + `@TenantId`, `TenantContext`, JWT `org` claim, suspended-org block. Tenant-scoped uniques and composite FKs. Cache prefixes, Kafka/SSE/Redis messages, schedulers, file prefixes, AI `organisationId`. Isolation test suite + ArchUnit rules. Migrate the design partner's instance in as an org (or keep it dedicated) | **4–6 wks** | Run 2+ dealerships on one deployment, provisioned by you with SQL or a script. Internal only |
| **2. Assisted onboarding + org admin** | `platform_users` + platform login. Org provisioning API. Owner invitation. Onboarding progress + wizard endpoints (7.2). Role templates + scope presets. Bulk invites. Effective-access preview. Org settings. Import centre with dry-run | **3–4 wks** | **Sell to dealerships 2–10** on the shared platform, onboarding each in under a week |
| **3. Commercial** | Plans, subscriptions, feature flags, limit enforcement, usage metering. Manual invoicing, then a payment provider. Trial + self-signup (optional) | **2–3 wks** | Published tiers. Trials if self-signup is on |
| **4. Support & compliance** | Platform console (org list, usage, health, suspend/reactivate). Support sessions with consent. Announcements. Org export + offboarding purge. MFA (TOTP). Lockout + rate limiting | **2–3 wks** | Confident answers to "how do you protect our data?" and "how do we leave?". Larger groups |
| **5. Enterprise (on demand)** | Dedicated database per org (`db_route`). Permission-based gating → custom roles. Branch grouping above storage locations. A managed departments list. SSO. Custom branding/domains | 2–6 wks per item | Dealer groups with 10+ branches |

**Total to a sellable multi-tenant SaaS (Phases 0–4): about 14–20 weeks.**

### Why Phase 0 first (dedicated instance)

| Benefit | Requirement |
|---------|-------------|
| Revenue and real feedback 3–4 weeks from now instead of 4+ months | One deployment per customer (Docker Compose on one VM is enough at this size) |
| No risk of a cross-tenant leak, because there is only one tenant | Escalation fixes, email, invitations, revocation, prod config hardening (all needed in SaaS anyway, nothing wasted) |
| The design partner shapes the onboarding wizard and import templates | A written runbook: provision VM → set env (`JWT_SECRET`, DB, Redis, mail, storage) → run → create the Owner by invitation → import → train |
| Later migration into the shared platform is a back-fill with `organisation_id = <their org>` | Keep their instance on the same code version. Merge it in by export/import, or leave it dedicated as an "enterprise" deal |

Cost to watch: each dedicated instance adds patching and backup work. Cap it at 1–3 customers before Phase 1 is done.

---

## 12. Open decisions

| # | Decision | Options | Recommendation |
|---|----------|---------|----------------|
| 1 | First customer: dedicated instance or wait for multi-tenancy? | Dedicated now / wait 3–4 months | **Dedicated now** (Phase 0), as a paid pilot |
| 2 | Tenancy model | Shared + `organisation_id` / schema per tenant / DB per tenant | **Shared + `organisation_id`**, with `db_route` for large customers later |
| 3 | Employee email: global or per org? | Global unique (one person = one org) / `(org, email)` with an org picker at login | **Global for now.** Simpler login, and few people work at two competing dealers. Revisit if groups need shared staff |
| 4 | Platform users: separate table or employees with a null org? | Separate `platform_users` / employees `organisation_id NULL` | **Separate table.** Platform accounts can't appear in org queries or be granted org roles |
| 5 | Rename `SUPER_ADMIN` to `OWNER`? | Rename the enum now / relabel in the UI only | **UI relabel now**, enum rename only if it causes confusion later |
| 6 | Custom roles per org? | Build now / templates only | **Templates only** until permission-based gating exists (Phase 5) |
| 7 | Branch = storage location? | Yes / add a `branches` table grouping locations | **Yes for now.** Add `branches` when a customer has several yards per branch |
| 8 | Departments | Build a `departments` table, or keep free text | **Keep free text for now**, but offer a dropdown of existing values in the UI so scopes and employees use the same spelling |
| 9 | Self-signup trials | Build in Phase 3 / assisted only | **Assisted only** until ~10 customers, then reconsider |
| 10 | AI training data | Per-org models / pooled across orgs (anonymised) / pooled with opt-in | **Per-org inference filtering is mandatory. Pooled training only with explicit contract opt-in.** Default off |
| 11 | Support access default | Consent required / always-on for support | **Consent required**, read-only by default, plus audited break-glass |
| 12 | Suspended org: can the Owner log in? | Fully blocked / Owner read-only + export | **Owner read-only + export.** Avoids hostage situations and disputes |
| 13 | Billing | Payment provider now / manual invoices | **Manual invoices** until about 10 paying orgs. Keep `subscriptions` as the source of truth either way |
| 14 | Data retention after offboarding | 30 / 90 / 180 days | **90 days**, stated in the contract |
| 15 | Email provider | SMTP relay / transactional API (SES, Postmark, etc.) | **A transactional provider through SMTP** (Spring Mail), so you can switch providers without code changes |
| 16 | File storage for hosted customers | Implement S3 / persistent volume | **Implement S3 in Phase 0.** Production config already expects it, and per-org prefixes depend on it |

---

Last updated: December 5, 2026
