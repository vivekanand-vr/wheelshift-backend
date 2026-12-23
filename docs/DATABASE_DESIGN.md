# WheelShift Pro - Database Design Diagram (Updated with File Storage)

## Complete Database Schema with Motorcycle Support and File Storage Integration

The overview below shows the core tables and their relationships, including the `event_attendees` join table added in V26. The full Mermaid ERD with every column follows it.

![Core entity-relationship diagram](images/erd-core.png)

> **Time zone:** all `DATETIME` / `TIMESTAMP` values are stored in UTC (`hibernate.jdbc.time_zone=UTC`, JVM default time zone pinned to UTC). The API serializes them as ISO-8601 with `Z`.

```mermaid
erDiagram
    %% Core Entities - Cars
    CAR_MODELS {
        BIGINT id PK
        VARCHAR make
        VARCHAR model
        VARCHAR variant
        VARCHAR emission_norm
        VARCHAR body_type
        VARCHAR fuel_type
        VARCHAR transmission_type
        INT gears
        DECIMAL ex_showroom_price "Ex-showroom price in INR"
        VARCHAR model_image_id "File ID for model image"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    CARS {
        BIGINT id PK
        VARCHAR vin_number UK
        VARCHAR registration_number UK
        BIGINT car_model_id FK
        VARCHAR color
        INT mileage_km
        INT year
        INT engine_cc
        VARCHAR status
        BIGINT storage_location_id FK
        DECIMAL purchase_price
        DATE purchase_date
        DECIMAL selling_price
        VARCHAR primary_image_id "Primary car image"
        TEXT gallery_image_ids "Gallery images (comma-separated; API returns List)"
        TEXT document_file_ids "Documents (comma-separated; API returns List)"
        INT doors "Merged from car_detailed_specs"
        INT seats "Merged from car_detailed_specs"
        INT cargo_capacity_liters "Merged from car_detailed_specs"
        DECIMAL acceleration_0_100 "Merged from car_detailed_specs"
        INT top_speed_kmh "Merged from car_detailed_specs"
        JSON features "Merged from car_features as JSON"
        VARCHAR description "Optional vehicle description (max 600 chars)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Core Entities - Motorcycles
    MOTORCYCLE_MODELS {
        BIGINT id PK
        VARCHAR make
        VARCHAR model
        VARCHAR variant
        INT year
        INT engine_capacity
        VARCHAR fuel_type
        VARCHAR transmission_type
        VARCHAR vehicle_type
        DECIMAL ex_showroom_price "Ex-showroom price in INR"
        VARCHAR model_image_id "File ID for model image"
        BOOLEAN is_active
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    MOTORCYCLES {
        BIGINT id PK
        VARCHAR vin_number UK
        VARCHAR registration_number UK
        VARCHAR engine_number
        VARCHAR chassis_number
        BIGINT motorcycle_model_id FK
        VARCHAR color
        INT mileage_km
        INT manufacture_year
        DATE registration_date
        VARCHAR status
        BIGINT storage_location_id FK
        DECIMAL purchase_price
        DATE purchase_date
        DECIMAL selling_price
        DECIMAL minimum_price
        INT previous_owners
        DATE insurance_expiry_date
        DATE pollution_certificate_expiry
        BOOLEAN is_financed
        BOOLEAN is_accidental
        TEXT description
        VARCHAR primary_image_id "Primary motorcycle image"
        TEXT gallery_image_ids "Gallery images (comma-separated; API returns List)"
        TEXT document_file_ids "Documents (comma-separated; API returns List)"
        VARCHAR engine_type "Merged from motorcycle_detailed_specs"
        DECIMAL max_power_bhp "Merged from motorcycle_detailed_specs"
        DECIMAL max_torque_nm "Merged from motorcycle_detailed_specs"
        VARCHAR cooling_system "Merged from motorcycle_detailed_specs"
        DECIMAL fuel_tank_capacity "Merged from motorcycle_detailed_specs"
        DECIMAL claimed_mileage_kmpl "Merged from motorcycle_detailed_specs"
        INT length_mm "Merged from motorcycle_detailed_specs"
        INT width_mm "Merged from motorcycle_detailed_specs"
        INT height_mm "Merged from motorcycle_detailed_specs"
        INT wheelbase_mm "Merged from motorcycle_detailed_specs"
        INT ground_clearance_mm "Merged from motorcycle_detailed_specs"
        INT kerb_weight_kg "Merged from motorcycle_detailed_specs"
        VARCHAR front_brake_type "Merged from motorcycle_detailed_specs"
        VARCHAR rear_brake_type "Merged from motorcycle_detailed_specs"
        BOOLEAN abs_available "Merged from motorcycle_detailed_specs"
        VARCHAR front_suspension "Merged from motorcycle_detailed_specs"
        VARCHAR rear_suspension "Merged from motorcycle_detailed_specs"
        VARCHAR front_tyre_size "Merged from motorcycle_detailed_specs"
        VARCHAR rear_tyre_size "Merged from motorcycle_detailed_specs"
        BOOLEAN has_electric_start "Merged from motorcycle_detailed_specs"
        BOOLEAN has_kick_start "Merged from motorcycle_detailed_specs"
        BOOLEAN has_digital_console "Merged from motorcycle_detailed_specs"
        BOOLEAN has_usb_charging "Merged from motorcycle_detailed_specs"
        BOOLEAN has_led_lights "Merged from motorcycle_detailed_specs"
        TEXT additional_features "Merged from motorcycle_detailed_specs"
        VARCHAR description "Optional vehicle description (max 600 chars)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    MOTORCYCLE_INSPECTIONS {
        BIGINT id PK
        BIGINT motorcycle_id FK
        DATE inspection_date
        BIGINT inspector_id FK
        VARCHAR overall_condition
        VARCHAR engine_condition
        VARCHAR transmission_condition
        VARCHAR suspension_condition
        VARCHAR brake_condition
        VARCHAR tyre_condition
        VARCHAR electrical_condition
        VARCHAR body_condition
        BOOLEAN has_accident_history
        BOOLEAN requires_repair
        DECIMAL estimated_repair_cost
        TEXT repair_notes
        TEXT inspection_image_ids "Inspection photos (comma-separated)"
        VARCHAR inspection_report_file_id "Inspection report PDF"
        BOOLEAN passed
        TEXT notes
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    CAR_INSPECTIONS {
        BIGINT id PK
        BIGINT car_id FK
        DATE inspection_date
        VARCHAR inspector_name "Inspector name (not a FK)"
        TEXT exterior_condition
        TEXT interior_condition
        TEXT mechanical_condition
        TEXT electrical_condition
        TEXT accident_history
        TEXT required_repairs
        DECIMAL estimated_repair_cost
        BOOLEAN inspection_pass
        VARCHAR report_url
        TEXT inspection_image_ids "Inspection photos (comma-separated)"
        VARCHAR inspection_report_file_id "Inspection report PDF"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    CAR_MOVEMENTS {
        BIGINT id PK
        BIGINT car_id FK
        BIGINT from_location_id FK
        BIGINT to_location_id FK
        DATETIME moved_at
        BIGINT moved_by_employee_id FK
    }

    MOTORCYCLE_MOVEMENTS {
        BIGINT id PK
        BIGINT motorcycle_id FK
        BIGINT from_location_id FK
        BIGINT to_location_id FK
        DATETIME moved_at
        BIGINT moved_by_employee_id FK
        TEXT notes
    }

    %% Storage & Location
    STORAGE_LOCATIONS {
        BIGINT id PK
        VARCHAR name
        VARCHAR address
        VARCHAR contact_person
        VARCHAR contact_number
        INT total_capacity
        INT current_car_count "Active (non-SOLD) cars at this location"
        INT current_motorcycle_count "Active (non-SOLD) motorcycles at this location"
        VARCHAR location_image_id "Location photo"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Clients & Employees
    CLIENTS {
        BIGINT id PK
        VARCHAR name
        VARCHAR email UK
        VARCHAR phone
        VARCHAR location
        VARCHAR status
        INT total_purchases
        DATE last_purchase
        VARCHAR profile_image_id "Client profile photo"
        TEXT document_file_ids "Client documents (comma-separated)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    EMPLOYEES {
        BIGINT id PK
        VARCHAR name
        VARCHAR email UK
        VARCHAR password_hash
        VARCHAR phone
        VARCHAR department
        VARCHAR position
        DATE join_date
        VARCHAR status
        DATETIME last_login
        VARCHAR profile_image_id "Employee profile photo"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Transactions - Inquiries
    INQUIRIES {
        BIGINT id PK
        BIGINT car_id FK
        BIGINT motorcycle_id FK
        VARCHAR vehicle_type
        BIGINT client_id FK
        BIGINT assigned_employee_id FK
        VARCHAR inquiry_type
        TEXT message
        VARCHAR status
        TEXT response
        DATETIME response_date
        TEXT attachment_file_ids "Inquiry attachments (comma-separated)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Transactions - Reservations
    RESERVATIONS {
        BIGINT id PK
        BIGINT car_id FK "Not unique since V27 (index idx_reservation_car)"
        BIGINT motorcycle_id FK
        VARCHAR vehicle_type
        BIGINT client_id FK
        DATETIME reservation_date
        DATETIME expiry_date
        VARCHAR status
        DECIMAL deposit_amount
        BOOLEAN deposit_paid
        TEXT notes
        TEXT reservation_document_ids "Reservation docs (comma-separated)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Transactions - Sales
    SALES {
        BIGINT id PK
        BIGINT car_id FK "Nullable since V25"
        BIGINT motorcycle_id FK
        VARCHAR vehicle_type "NOT NULL since V25 (CAR or MOTORCYCLE)"
        BIGINT client_id FK
        BIGINT employee_id FK
        DATETIME sale_date
        DECIMAL sale_price
        DECIMAL commission_rate
        DECIMAL total_commission
        VARCHAR payment_method
        TEXT sale_document_ids "Sale documents (comma-separated)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Financial Transactions
    FINANCIAL_TRANSACTIONS {
        BIGINT id PK
        BIGINT car_id FK "Nullable since V24"
        BIGINT motorcycle_id FK
        VARCHAR vehicle_type "NOT NULL since V24 (CAR or MOTORCYCLE)"
        VARCHAR transaction_type
        DECIMAL amount
        DATETIME transaction_date
        TEXT description
        VARCHAR vendor_name
        TEXT transaction_file_ids "Transaction files (comma-separated)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% Events & Tasks
    EVENTS {
        BIGINT id PK
        VARCHAR type
        VARCHAR name
        BIGINT car_id FK
        BIGINT motorcycle_id FK
        VARCHAR vehicle_type
        VARCHAR title
        DATETIME start_time
        DATETIME end_time
        TEXT attachment_file_ids "Event attachments (comma-separated)"
        BIGINT client_id FK "V26, nullable, ON DELETE SET NULL"
        VARCHAR location "V26, max 255"
        TEXT notes "V26"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    EVENT_ATTENDEES {
        BIGINT event_id PK, FK "ON DELETE CASCADE"
        BIGINT employee_id PK, FK "ON DELETE CASCADE"
    }

    TASKS {
        BIGINT id PK
        VARCHAR title
        TEXT description
        VARCHAR status
        VARCHAR priority
        BIGINT assignee_id FK
        DATE due_date
        JSON tags
        TEXT attachment_file_ids "Task attachments (comma-separated)"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% File Storage System
    FILE_METADATA {
        BIGINT id PK
        VARCHAR file_id UK "UUID identifier"
        VARCHAR original_filename
        VARCHAR stored_filename
        VARCHAR file_type "IMAGE, PDF, EXCEL, CSV, DOCUMENT, OTHER"
        VARCHAR mime_type
        BIGINT file_size
        VARCHAR file_extension
        VARCHAR storage_path
        VARCHAR public_url
        VARCHAR upload_source
        VARCHAR uploaded_by
        VARCHAR status "ACTIVE, DELETED, ARCHIVED"
        TEXT metadata_json
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    %% RBAC System
    ROLES {
        BIGINT id PK
        VARCHAR name UK
        VARCHAR description
        BOOLEAN is_system
        TIMESTAMP created_at
        TIMESTAMP updated_at
        VARCHAR created_by
        VARCHAR updated_by
    }

    PERMISSIONS {
        BIGINT id PK
        VARCHAR name UK
        VARCHAR resource
        VARCHAR action
        VARCHAR description
        TIMESTAMP created_at
        TIMESTAMP updated_at
        VARCHAR created_by
        VARCHAR updated_by
    }

    ROLE_PERMISSIONS {
        BIGINT role_id FK
        BIGINT permission_id FK
    }

    EMPLOYEE_ROLES {
        BIGINT employee_id FK
        BIGINT role_id FK
    }

    EMPLOYEE_DATA_SCOPES {
        BIGINT id PK
        BIGINT employee_id FK
        VARCHAR scope_type "LOCATION, DEPARTMENT, ASSIGNMENT"
        VARCHAR scope_value
        VARCHAR effect "INCLUDE or EXCLUDE"
        VARCHAR description
        TIMESTAMP created_at
        TIMESTAMP updated_at
        VARCHAR created_by
        VARCHAR updated_by
    }

    RESOURCE_ACL {
        BIGINT id PK
        VARCHAR resource_type "CAR, CLIENT, INQUIRY, RESERVATION, SALE, TRANSACTION"
        BIGINT resource_id
        VARCHAR subject_type "ROLE or EMPLOYEE"
        BIGINT subject_id
        VARCHAR access "READ, WRITE, ADMIN"
        VARCHAR reason
        BIGINT granted_by "Admin employee ID"
        TIMESTAMP created_at
        TIMESTAMP updated_at
        VARCHAR created_by
        VARCHAR updated_by
    }

    EMPLOYEE_PERMISSIONS {
        BIGINT id PK
        BIGINT employee_id FK
        BIGINT permission_id FK
        BIGINT granted_by "Admin employee ID"
        VARCHAR reason
        DATETIME created_at
        DATETIME updated_at
    }

    REFRESH_TOKENS {
        BIGINT id PK
        BIGINT employee_id FK
        VARCHAR token_hash UK "SHA-256"
        VARCHAR family_id "one per signed-in device"
        INT token_version
        DATETIME expires_at
        DATETIME used_at
        DATETIME created_at
    }

    PUSH_DEVICES {
        BIGINT id PK
        BIGINT employee_id FK
        VARCHAR token "Firebase token"
        VARCHAR token_hash UK "SHA-256"
        VARCHAR platform "ANDROID, IOS"
        VARCHAR device_name
        INT token_version
        DATETIME registered_at
    }

    %% Notifications System
    NOTIFICATION_EVENTS {
        BIGINT id PK
        VARCHAR event_type
        VARCHAR entity_type
        BIGINT entity_id
        JSON payload
        VARCHAR severity "INFO, WARN, CRITICAL"
        DATETIME occurred_at
        DATETIME created_at
    }

    NOTIFICATION_JOBS {
        BIGINT id PK
        BIGINT event_id FK
        VARCHAR recipient_type "EMPLOYEE, CLIENT, ROLE"
        BIGINT recipient_id
        VARCHAR channel "EMAIL, SMS, WHATSAPP, PUSH, IN_APP, WEBHOOK"
        VARCHAR status "PENDING, SCHEDULED, SENT, FAILED, CANCELLED"
        DATETIME scheduled_for
        VARCHAR dedup_key UK
        INT retries
        VARCHAR last_error
        DATETIME last_attempt_at "last re-publish; V42"
        DATETIME sent_at
        DATETIME created_at
        DATETIME updated_at
    }

    NOTIFICATION_DELIVERIES {
        BIGINT id PK
        BIGINT job_id FK
        VARCHAR provider
        VARCHAR provider_message_id
        VARCHAR status "SENT, DELIVERED, BOUNCED, FAILED"
        DATETIME sent_at
        DATETIME delivered_at
        VARCHAR error_message
        DATETIME created_at
    }

    NOTIFICATION_TEMPLATES {
        BIGINT id PK
        VARCHAR name
        VARCHAR channel "EMAIL, SMS, WHATSAPP, PUSH, IN_APP, WEBHOOK"
        VARCHAR locale
        INT version
        VARCHAR subject
        TEXT content
        JSON variables
        BIGINT created_by_employee_id FK
        DATETIME created_at
        DATETIME updated_at
    }

    NOTIFICATION_PREFERENCES {
        BIGINT id PK
        VARCHAR principal_type "EMPLOYEE, CLIENT, ROLE, COMPANY"
        BIGINT principal_id
        VARCHAR event_type
        VARCHAR channel "EMAIL, SMS, WHATSAPP, PUSH, IN_APP, WEBHOOK"
        BOOLEAN enabled
        VARCHAR frequency "IMMEDIATE, DIGEST"
        TIME quiet_hours_start
        TIME quiet_hours_end
        VARCHAR severity_threshold
        DATETIME created_at
        DATETIME updated_at
    }

    NOTIFICATION_PROVIDERS {
        BIGINT id PK
        VARCHAR channel "EMAIL, SMS, WHATSAPP, PUSH, WEBHOOK"
        VARCHAR name
        JSON config
        BOOLEAN is_primary
        INT priority
        BOOLEAN enabled
        DATETIME created_at
        DATETIME updated_at
    }

    NOTIFICATION_DIGESTS {
        BIGINT id PK
        VARCHAR recipient_type "EMPLOYEE, CLIENT, ROLE"
        BIGINT recipient_id
        DATETIME window_start
        DATETIME window_end
        TEXT compiled_content
        VARCHAR channel "EMAIL, SMS, PUSH, IN_APP"
        VARCHAR status "PENDING, SENT"
        DATETIME sent_at
        DATETIME created_at
    }

    FILE_ACCESS_LOGS {
        BIGINT id PK
        VARCHAR file_id FK
        VARCHAR access_type "VIEW, DOWNLOAD, DELETE"
        VARCHAR accessed_by
        VARCHAR ip_address
        TEXT user_agent
        DATETIME accessed_at
    }

    %% Relationships - Cars
    CARS }o--|| CAR_MODELS : "is model"
    CARS }o--o| STORAGE_LOCATIONS : "stored at"
    CARS ||--o{ CAR_INSPECTIONS : "inspected"

    %% Relationships - Motorcycles
    MOTORCYCLES }o--|| MOTORCYCLE_MODELS : "is model"
    MOTORCYCLES }o--o| STORAGE_LOCATIONS : "stored at"
    MOTORCYCLES ||--o{ MOTORCYCLE_INSPECTIONS : "inspected"

    %% Relationships - Inquiries
    INQUIRIES }o--o| CARS : "about car"
    INQUIRIES }o--o| MOTORCYCLES : "about motorcycle"
    INQUIRIES }o--|| CLIENTS : "from"
    INQUIRIES }o--o| EMPLOYEES : "assigned to"

    %% Relationships - Reservations
    RESERVATIONS }o--o| CARS : "reserves car"
    RESERVATIONS }o--o| MOTORCYCLES : "reserves motorcycle"
    RESERVATIONS }o--|| CLIENTS : "by"

    %% Relationships - Sales
    SALES }o--o| CARS : "sells car"
    SALES }o--o| MOTORCYCLES : "sells motorcycle"
    SALES }o--|| CLIENTS : "to"
    SALES }o--|| EMPLOYEES : "by"

    %% Relationships - Financial
    FINANCIAL_TRANSACTIONS }o--o| CARS : "for car"
    FINANCIAL_TRANSACTIONS }o--o| MOTORCYCLES : "for motorcycle"

    %% Relationships - Events
    EVENTS }o--o| CARS : "related to car"
    EVENTS }o--o| MOTORCYCLES : "related to motorcycle"
    EVENTS }o--o| CLIENTS : "with client"
    EVENTS ||--o{ EVENT_ATTENDEES : "has attendee"
    EVENT_ATTENDEES }o--|| EMPLOYEES : "attended by"

    %% Relationships - Inspections
    MOTORCYCLE_INSPECTIONS }o--|| EMPLOYEES : "inspected by"

    %% Relationships - Movements
    CAR_MOVEMENTS }o--|| CARS : "tracks car"
    CAR_MOVEMENTS }o--o| STORAGE_LOCATIONS : "from location"
    CAR_MOVEMENTS }o--|| STORAGE_LOCATIONS : "to location"
    CAR_MOVEMENTS }o--o| EMPLOYEES : "moved by"
    
    MOTORCYCLE_MOVEMENTS }o--|| MOTORCYCLES : "tracks motorcycle"
    MOTORCYCLE_MOVEMENTS }o--o| STORAGE_LOCATIONS : "from location"
    MOTORCYCLE_MOVEMENTS }o--|| STORAGE_LOCATIONS : "to location"
    MOTORCYCLE_MOVEMENTS }o--o| EMPLOYEES : "moved by"

    %% Relationships - Tasks
    TASKS }o--o| EMPLOYEES : "assigned to"

    %% Relationships - RBAC
    ROLE_PERMISSIONS }o--|| ROLES : "has"
    ROLE_PERMISSIONS }o--|| PERMISSIONS : "grants"
    EMPLOYEE_ROLES }o--|| EMPLOYEES : "has"
    EMPLOYEE_ROLES }o--|| ROLES : "assigned"
    EMPLOYEES ||--o{ EMPLOYEE_DATA_SCOPES : "has scope"
    EMPLOYEES ||--o{ EMPLOYEE_PERMISSIONS : "direct permission"
    PERMISSIONS ||--o{ EMPLOYEE_PERMISSIONS : "granted to"

    %% Relationships - Notifications
    NOTIFICATION_EVENTS ||--o{ NOTIFICATION_JOBS : "triggers"
    NOTIFICATION_JOBS ||--o{ NOTIFICATION_DELIVERIES : "attempts"
    NOTIFICATION_TEMPLATES }o--o| EMPLOYEES : "created by"

    %% Relationships - File Access
    FILE_METADATA ||--o{ FILE_ACCESS_LOGS : "access tracked"
```

## Key Design Principles

### 1. **Dual Vehicle Support**
- Separate but parallel structures for cars and motorcycles
- Shared entities (Storage, Clients, Employees) support both
- Transaction entities use polymorphic relationships via `vehicle_type` discriminator

### 2. **File Storage Integration**
- **No direct relationships** between entities and file_metadata table
- Files referenced by **UUID file IDs** stored as VARCHAR or TEXT columns
- Single files: VARCHAR(64) for file ID (e.g., `primary_image_id`, `profile_image_id`)
- Multiple files: TEXT for comma-separated file IDs (e.g., `gallery_image_ids`, `document_file_ids`)
- **Benefits:**
  - Simple implementation without junction tables
  - Easy migration from local storage to S3/cloud
  - Centralized file metadata management
  - Flexible URL generation based on storage backend

### 3. **Referential Integrity**
- Foreign key constraints ensure data consistency
- Cascade rules prevent orphaned records
- Check constraints validate business rules
- File IDs are **not** foreign keys (allows flexibility for deleted files)

### 4. **Denormalization for Performance** (Updated)
- Separate model catalogs (car_models, motorcycle_models)
- **Detailed specs merged into main tables** (cars, motorcycles) for better query performance
- **Car features stored as JSON** in cars table for flexibility
- Transaction history preserved independently
- File metadata centralized in file_metadata table

### 5. **Audit Trail**
- All tables include `created_at` and `updated_at` timestamps
- Extends from `BaseEntity` for automatic auditing
- JPA auditing enabled via `@EntityListeners`
- File access logs tracked separately in file_access_logs table

### 6. **Flexible Transactions**
- Inquiries, Sales, Reservations, and Financial Transactions support both vehicles
- `vehicle_type` enum distinguishes car vs motorcycle (NOT NULL on `sales` and `financial_transactions` since V24/V25)
- The "exactly one vehicle reference" rule is enforced in the **service layer**. A database CHECK constraint could not be added on `sales` / `financial_transactions` because MySQL rejects CHECK constraints on columns used by FKs with referential actions (error 3823)

### 7. **RBAC Integration**
- Role-based permissions apply across all entities
- `employee_data_scopes` allows location / assignment / department-based data filtering per employee, enforced in every business module (see [rbac/README.md](rbac/README.md) section 6)
- `resource_acl` supports per-resource ACLs for CAR, CLIENT, INQUIRY, RESERVATION, SALE, TRANSACTION
- `employee_permissions` allows custom permissions assigned directly to individual employees
- LOCATION scopes apply to cars and motorcycles alike (by storage location); there is no vehicle-type scope
- Resource ACLs cover cars but not motorcycles (motorcycles are not an ACL resource type)

## File Storage Column Summary

### Single Image/File Columns (VARCHAR 64)
| Entity | Column Name | Purpose |
|--------|-------------|---------|
| car_models | model_image_id | Representative model image |
| motorcycle_models | model_image_id | Representative model image |
| cars | primary_image_id | Main/featured car image |
| motorcycles | primary_image_id | Main/featured motorcycle image |
| car_inspections | inspection_report_file_id | PDF inspection report |
| motorcycle_inspections | inspection_report_file_id | PDF inspection report |
| employees | profile_image_id | Employee profile photo |
| clients | profile_image_id | Client profile photo |
| storage_locations | location_image_id | Storage facility photo |

### Multiple Files Columns (TEXT - Comma-separated IDs)
| Entity | Column Name | Purpose |
|--------|-------------|---------|
| cars | gallery_image_ids | Car photo gallery |
| cars | document_file_ids | RC, insurance, etc. |
| motorcycles | gallery_image_ids | Motorcycle photo gallery |
| motorcycles | document_file_ids | RC, insurance, PUC, etc. |
| car_inspections | inspection_image_ids | Inspection photos |
| motorcycle_inspections | inspection_image_ids | Inspection photos |
| clients | document_file_ids | ID proof, address proof |
| sales | sale_document_ids | Invoice, receipt, agreement |
| financial_transactions | transaction_file_ids | Receipts, invoices |
| events | attachment_file_ids | Event-related files |

> These columns stay comma-separated `TEXT` in the database. Since the API contract update, `CarResponse` / `MotorcycleResponse` expose `galleryImageIds` and `documentFileIds` as JSON arrays (`List<String>`). File URLs in responses are never stored: they are generated per request as signed, expiring links (`/api/v1/files/public/{fileId}?exp=…&sig=…`).
| inquiries | attachment_file_ids | Inquiry attachments |
| reservations | reservation_document_ids | Deposit receipt, agreement |
| tasks | attachment_file_ids | Task-related files |

## Entity Relationships Summary

| Entity | Related To |
|--------|------------|
| **Cars** | → Car Models, Storage Locations, Inspections, Movements |
| **Motorcycles** | → Motorcycle Models, Storage Locations, Inspections, Movements |
| **Inquiries** | → Cars OR Motorcycles, Clients, Employees |
| **Reservations** | → Cars OR Motorcycles (many-to-one: a vehicle can have many reservations over time, at most one `PENDING`/`CONFIRMED`), Clients |
| **Sales** | → Cars OR Motorcycles, Clients, Employees |
| **Financial Transactions** | → Cars OR Motorcycles |
| **Events** | → Cars OR Motorcycles, Clients (optional), Employees via Event Attendees |
| **Event Attendees** | → Events, Employees (join table, V26) |
| **Storage Locations** | ← Cars, Motorcycles |
| **Car Movements** | → Cars, Storage Locations, Employees |
| **Motorcycle Movements** | → Motorcycles, Storage Locations, Employees |
| **Employees** | ← Inquiries, Sales, Tasks, Inspections, Employee Roles, Employee Permissions, Employee Data Scopes, Movements, Event Attendees |
| **Clients** | ← Inquiries, Reservations, Sales, Events |
| **File Metadata** | Referenced by all entities with file storage columns (no FK); ← File Access Logs |
| **Roles** | ← Role Permissions, Employee Roles |
| **Permissions** | ← Role Permissions, Employee Permissions |
| **Notification Events** | → Notification Jobs → Notification Deliveries |
| **Notification Templates** | Referenced by notification jobs at send time |

## Database Statistics (After Seeding)

### Vehicles
- **Car Models**: ~1,201 models seeded from `car-models.csv` (V16) across 40+ manufacturers
- **Motorcycle Models**: ~361 models seeded from `motorcycle-models.csv` (V17) across 25+ brands
- **Sample Cars**: 20+ cars with complete details
- **Sample Motorcycles**: 15 motorcycles with complete details
- **Vehicle Types**: Sedan, SUV, Hatchback, Motorcycle, Scooter, Sport Bike, Cruiser, Off-Road, Dirt Bike, Touring, Naked, Café Racer
- **Price Coverage**: Ex-showroom prices included for all seeded car and motorcycle models
- **Manufacturers**: Honda, Hero, Yamaha, Royal Enfield, TVS, Bajaj, Suzuki, KTM, Ather, Ola Electric, Toyota, Maruti, Hyundai, Tata, Mahindra, etc.

### File Storage
- **Supported File Types**: IMAGE, PDF, EXCEL, CSV, DOCUMENT, OTHER
- **Max File Size**: 20 MB by default (`file.storage.max-file-size`; published at `GET /api/v1/meta/file-types`)
- **Storage Segregation**: Files organized by type in separate directories
- **File Statuses**: ACTIVE, DELETED, ARCHIVED

### Transactions
- **Fuel Types**: Petrol, Diesel, Electric, CNG, Hybrid
- **Transmission Types**: Manual, Automatic, CVT, AMT
- **Car Status Types**: AVAILABLE, RESERVED, SOLD, MAINTENANCE
- **Motorcycle Status Types**: AVAILABLE, RESERVED, SOLD, MAINTENANCE, INSPECTION_PENDING, ON_HOLD, DAMAGED, TRANSFER_PENDING, EXPORTED

## S3 Migration Considerations

The current design stores file IDs (UUIDs) rather than direct URLs, making cloud migration straightforward:

### Current Architecture (Local Storage)
```
Entity → File ID (VARCHAR) → File Metadata Table → Local Storage Path
                                                  → Public URL Generation
```

### Future Architecture (S3/Cloud)
```
Entity → File ID (VARCHAR) → File Metadata Table → S3 Storage Path
                                                  → S3 Public URL Generation
```

**Migration Steps:**
1. Update `file_metadata.storage_path` to S3 paths
2. Update `file_metadata.public_url` to S3 URLs (note: API responses currently return signed `/files/public/{fileId}` links generated from `file.storage.access-url`, not the stored `public_url`)
3. Migrate physical files from local storage to S3
4. Update `FileStorageServiceImpl` to use S3 client
5. **No changes needed** in entity files or business logic!

**Benefits:**
- Zero downtime migration possible
- Gradual migration (file by file or type by type)
- Easy rollback if needed
- Application code remains unchanged
- URLs updated automatically via file_metadata table

## Recent Schema Changes (V15–V49)

### V28–V49 at a glance (December 2026)

| Version | Change | Why |
|---------|--------|-----|
| V28 | `employees.token_version` | revoke issued JWTs (password change, deactivation, logout-all) |
| V29 | reservation status `FULFILLED` (data fix only) | a sale consumes its reservations |
| V30 | recount `storage_locations.current_car_count` / `current_motorcycle_count` | counts had drifted without the V19 triggers |
| V31 | `notification_jobs.read_at` | read state separate from delivery state |
| V32 | `tasks.created_by_id` + IN_APP templates | notify the task creator |
| V33 | `financial_transactions.sale_id` (FK, `ON DELETE SET NULL`) | link the ledger row to its sale |
| V34 | `version` on `cars`, `motorcycles`, `reservations`; `uk_sale_motorcycle`; generated `reservations.active_vehicle_key` + `uk_reservation_active_vehicle` | optimistic locking; one sale per motorcycle; one active reservation per vehicle (the key is `VIRTUAL`: MySQL rejects a `STORED` generated column over cascading foreign keys) |
| V35 | `events` reminder marks, `storage_locations` alert level | scheduled alerts fire once |
| V36 | `notification_preferences.time_zone` | quiet hours in the user's zone |
| V37 | `financial_transactions.payment_method` | ledger filter by payment method |
| V38 | `car_inspections.inspector_id` | inspections by employee |
| V39 | `reservations.expiry_reminder_sent_at` + templates | one expiry reminder per reservation |
| V40 | table `password_reset_tokens` | password reset and invitations (only the SHA-256 hash is stored) |
| V41 | data fix: vehicles left `RESERVED` after an expiry become `AVAILABLE` (logged in `v41_released_vehicles`) | expiry job did not release the vehicle |
| V42 | `notification_jobs.last_attempt_at`, indexes `idx_notification_jobs_retry`, `idx_notification_jobs_stuck` | retry/back-off of failed and stuck notifications |
| V43 | `financial_transactions.vehicle_type` nullable; type corrected on motorcycle inquiries and ledger rows | overheads such as rent belong to no vehicle; those rows were stored as `CAR` |
| V44 | data fix: cars `RESERVED` without an active reservation become `AVAILABLE` (logged in `v44_released_cars`) | test-drive events reserved cars and never released them |
| V45 | `inquiries.follow_up_date`, index `idx_inquiry_employee_follow_up` | follow-ups on the sales dashboard and in the lead list |
| V46 | table `refresh_tokens` | long sessions for the mobile app (only the SHA-256 hash is stored) |
| V47 | table `push_devices` | phones that receive push notifications |
| V48 | `reservations.car_id` nullable | motorcycle reservations have no car and could not be saved |
| V49 | `fk_movement_car` with `ON DELETE CASCADE` | a car that was ever moved could not be deleted (motorcycles already cascade) |

Every migration from V27 on has a script in `src/main/resources/db/rollbacks/` (enforced by `MigrationRollbackCoverageTest`); `MigrationsIT` applies all of them to a fresh MySQL 8.

### V27: Allow Repeat Reservations per Car
**Date:** December 2026

**Changes:**
1. **Added index `idx_reservation_car`** on `reservations.car_id` (the foreign key `fk_reservation_car` needs an index once the unique one is gone)
2. **Dropped unique index `uk_reservation_car`** on `reservations.car_id`

**Why:** the unique index meant a car could only ever be reserved once: after a cancelled or expired reservation, reserving it again failed. `Reservation.car` / `Reservation.motorcycle` are now `@ManyToOne` and `Car.reservations` is a list. The rule "only one active (`PENDING`/`CONFIRMED`) reservation per vehicle" is enforced in `ReservationServiceImpl` (`existsByCarIdAndStatusIn` / `existsByMotorcycleIdAndStatusIn`, `409 RESERVATION_EXISTS`).

**Rollback:** `rollback_V27.sql` restores `uk_reservation_car` after a pre-check; it fails (by design) once a car has more than one reservation row.

---

### V26: Event Client, Attendees, Location and Notes
**Date:** December 2026

**Changes:**
1. **Added to `events`:** `client_id BIGINT NULL` (FK `fk_event_client` → `clients.id`, `ON DELETE SET NULL`, index `idx_event_client`), `location VARCHAR(255) NULL`, `notes TEXT NULL`
2. **New table `event_attendees`** (`event_id`, `employee_id`), composite primary key, both FKs `ON DELETE CASCADE`, index `idx_event_attendee_employee`
   - Deleting an event or an employee removes the attendee rows, so neither delete is blocked
   - Deleting a client never fails because of past appointments; the event's `client_id` becomes NULL

**Why:** `GET /events/client/{id}` and `GET /events/employee/{id}` existed but always returned an empty page because events had no client or employee relationship. The API now accepts `clientId`, `attendeeIds[]` (max 50), `location` and `notes`, and returns `clientId`, `clientName`, `attendees[{id, name}]`, `location`, `notes`.

**Rollback:** `src/main/resources/db/rollbacks/rollback_V26.sql`

---

### V25: Make `sales.car_id` Nullable

**Changes:**
1. `sales.car_id` → `NULL` allowed, so motorcycle-only sale rows can be stored
2. Back-filled NULL `vehicle_type` rows to `'CAR'`, then made `sales.vehicle_type` `NOT NULL`
3. No XOR CHECK constraint (MySQL error 3823 with `fk_sale_motorcycle`); the car-or-motorcycle rule is enforced in the service layer

---

### V24: Make `financial_transactions.car_id` Nullable

**Changes:**
1. `financial_transactions.car_id` → `NULL` allowed, so motorcycle-only transactions can be stored
2. Back-filled NULL `vehicle_type` rows to `'CAR'`, then made `financial_transactions.vehicle_type` `NOT NULL`
3. No XOR CHECK constraint (MySQL error 3823 with `fk_transaction_motorcycle`); enforced in the service layer

> Later changes: V37 added `payment_method` and V43 made `vehicle_type` nullable again (`NULL` = no vehicle).

---

### V23: Notification Digest Support
- Replaced the single-column `idx_scheduled` index on `notification_jobs` with a compound index `idx_notification_jobs_digest (status, scheduled_for)` used by the hourly digest scheduler

### V22: Audit Logs Table
- New `audit_logs` table (`category`, `entity_id`, `action`, `level` INFO/REGULAR/HIGH/CRITICAL, `performed_by_id` FK → `employees` `ON DELETE SET NULL`, `details`, `created_at`)

---

### V17: Add Ex-Showroom Prices + Drop seating_capacity
**Date:** March 25, 2026

**Changes:**
1. **Added `ex_showroom_price DECIMAL(12,2)` to `car_models` table** (V1 schema)
   - Prices sourced from `car-models.csv` (`Ex-Showroom_Price` column)
   - Format parsed from Indian locale: "Rs. 2,92,667" → 292667
   - Populated via V16 seeder (1,201 rows)

2. **Added `ex_showroom_price DECIMAL(12,2)` to `motorcycle_models` table** (V9 schema)
   - Prices sourced from `motorcycle-models.csv` (`price` column — plain integer)
   - Populated via V17 seeder (361 rows)

3. **Removed `seating_capacity` from `motorcycle_models` table**
   - Column not tracked or relevant for dealership use-case
   - V17 migration runs `ALTER TABLE motorcycle_models DROP COLUMN seating_capacity`

**Benefits:**
- Enables price-based filtering and sorting of model catalogs
- Provides reference pricing for sales comparisons
- Cleaner motorcycle model schema

### V15: Car Table Structure Simplification
**Date:** March 15, 2026

**Changes:**
1. **Merged `car_detailed_specs` into `cars` table**
   - Added: `doors`, `seats`, `cargo_capacity_liters`, `acceleration_0_100`, `top_speed_kmh`
   - Eliminated separate one-to-one relationship
   - Improved query performance (no joins needed)

2. **Merged `car_features` into `cars` table as JSON**
   - Added: `features` (JSON column)
   - Replaced key-value table with flexible JSON storage
   - Simplified feature management

**Benefits:**
- Fewer joins in queries → Better performance
- Simpler codebase (no separate entities/DTOs)
- JSON features allow dynamic attributes
- Single table for complete car information

### V16: Motorcycle Table Structure Simplification
**Date:** March 15, 2026

**Changes:**
1. **Merged `motorcycle_detailed_specs` into `motorcycles` table**
   - Added 21 fields: engine specs, dimensions, braking, suspension, tires, features
   - Eliminated separate one-to-one relationship
   - Consistent with car table structure

**Benefits:**
- Consistent data model between cars and motorcycles
- Improved query performance
- Simplified mapper and service layer code
- Single source of truth for motorcycle data

---

### V20: Split Vehicle Count By Type
**Date:** March 26, 2026

**Changes:**
1. **Replaced `current_vehicle_count` with `current_car_count` and `current_motorcycle_count`** in `storage_locations`
   - Enables separate tracking of cars and motorcycles per location
   - Counts back-filled from live vehicle data on migration
   - Old CHECK constraints (`chk_capacity`, `chk_vehicle_count_positive`) dropped and replaced with type-specific ones

2. **Removed all database triggers** (V19 triggers dropped, none recreated)
   - `trg_cars_after_insert/update/delete` — removed
   - `trg_motorcycles_after_insert/update/delete` — removed
   - Counts are now maintained entirely at the **application/service layer** on vehicle add, delete, status change, and storage location transfer

**Benefits:**
- Eliminates MySQL error 1442 (trigger conflict with `storage_locations` subqueries in seed scripts)
- Finer-grained capacity reporting per vehicle type
- Simpler, more predictable count management in application code

---

### V21: Add Vehicle Description
**Date:** March 26, 2026

**Changes:**
1. **Added `description VARCHAR(600)` to `cars` table**
2. **Resized `description` on `motorcycles` from `TEXT` to `VARCHAR(600)`**
   - 600-character limit enforced via `@Size` validation at the application layer

---

**Last Updated:** December 22, 2026
**Version:** 2.10 (V48–V49: motorcycle reservations, deleting moved cars; V43–V47: optional vehicle on transactions, test-drive repair, follow-up date, refresh tokens, push devices; V28–V42: token revocation, concurrency control, ledger links, workflow notifications, password reset tokens, notification retries; V24–V27: nullable vehicle FKs, event attendees, repeat reservations)