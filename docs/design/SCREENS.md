# Screens

Every screen of the web app and the native mobile app: what it shows, what the user can do, and the states to draw. Read the [design brief](README.md) first. Field details are in [DATA_CONTRACT.md](DATA_CONTRACT.md).

Content and actions come from the backend. Layouts are recommendations.

**Contents:** [Screen list](#1-screen-list) · [Shared patterns](#2-shared-patterns) · [Sign-in](#3-sign-in-and-account) · [Dashboards](#4-dashboards) · [Vehicles](#5-vehicles) · [Inspections](#6-inspections) · [Locations and models](#7-locations-and-vehicle-models) · [Clients](#8-clients) · [Leads](#9-leads-inquiries) · [Reservations and sales](#10-reservations-and-sales) · [Finance](#11-transactions) · [Tasks and calendar](#12-tasks-and-calendar) · [Notifications](#13-notifications) · [Administration](#14-administration)

---

## 1. Screen list

**P1** = first prototype · **P2** = complete daily use · **P3** = administration.
**App** = also in the mobile app. Web routes are suggestions. Roles: SA super admin, AD admin, SL sales, IN inspector, FI finance, SM store manager.

| ID | Screen | Web route | App | Roles | Priority |
|---|---|---|:--:|---|:--:|
| A1 | Sign in | `/login` | Yes | All | P1 |
| A2 | Forgot password | `/forgot-password` | Yes | All | P2 |
| A3 | Reset password / accept invitation | `/reset-password`, `/set-password` | No, opens in the browser | All | P2 |
| A4 | My profile and security | `/profile` | Yes | All | P2 |
| D1 | Dashboard, sales | `/dashboard` | Yes | SL | P1 |
| D2 | Dashboard, inspector | `/dashboard` | Yes | IN | P1 |
| D3 | Dashboard, store manager | `/dashboard` | Yes | SM | P2 |
| D4 | Dashboard, finance | `/dashboard` | Yes | FI | P2 |
| D5 | Dashboard, admin | `/dashboard` | Yes | SA, AD | P2 |
| V1 | Vehicle list | `/cars`, `/motorcycles` | Yes | All | P1 |
| V2 | Vehicle detail | `/cars/[id]`, `/motorcycles/[id]` | Yes | All | P1 |
| V3 | Add / edit vehicle | `/cars/new`, `/cars/[id]/edit` | Yes | SA, AD, SM | P2 |
| V4 | Move vehicle (dialog) | – | Yes | SA, AD, SM | P1 |
| I1 | To inspect | `/inspections/queue` | Yes | All | P1 |
| I2 | Inspection history | `/inspections` | Yes | All | P2 |
| I3 | New / edit inspection | `/inspections/new` | Yes | SA, AD, IN; SM create only | P1 |
| I4 | Inspection detail | `/inspections/cars/[id]`, `/inspections/motorcycles/[id]` | Yes | All | P2 |
| S1 | Locations | `/locations` | Yes | All | P2 |
| S2 | Location detail | `/locations/[id]` | Yes | All | P2 |
| M1 | Vehicle models | `/vehicle-models` | No | All (edit: SA, AD) | P3 |
| C1 | Clients | `/clients` | Yes | All | P2 |
| C2 | Client detail | `/clients/[id]` | Yes | All | P2 |
| L1 | Leads | `/leads` | Yes | SA, AD, SL, SM | P1 |
| L2 | Lead detail | `/leads/[id]` | Yes | SA, AD, SL, SM | P1 |
| L3 | New lead (dialog or sheet) | – | Yes | SA, AD, SL | P1 |
| R1 | Reservations | `/reservations` | Yes | SA, AD, SL, FI, SM | P1 |
| R2 | Reservation detail | `/reservations/[id]` | Yes | SA, AD, SL, FI, SM | P1 |
| X1 | Sales | `/sales` | Yes | SA, AD, SL, FI | P2 |
| X2 | Sale detail | `/sales/[id]` | Yes | SA, AD, SL, FI | P2 |
| X3 | New sale | `/sales/new` | Yes | SA, AD, SL | P1 |
| F1 | Transactions | `/transactions` | Yes | SA, AD, FI | P2 |
| F2 | New / edit transaction | – | Yes | Create: SA, AD, FI · edit: SA, FI | P2 |
| T1 | Task board and list | `/tasks` | Yes | All | P2 |
| T2 | Task detail | `/tasks/[id]` | Yes | All | P2 |
| K1 | Calendar | `/calendar` | Yes | All (edit: SA, AD, SL, SM) | P2 |
| N1 | Notifications | `/notifications` | Yes | All | P2 |
| N2 | Notification preferences | `/settings/notifications` | Yes | All | P3 |
| E1 | Employees | `/employees` | No | SA, AD | P3 |
| E2 | Employee detail | `/employees/[id]` | No | SA, AD | P3 |
| P1 | Roles and permissions | `/access-control` | No | SA, AD | P3 |
| G1 | Audit log | `/audit-log` | No | SA, AD | P3 |
| G2 | Notification templates | `/settings/templates` | No | SA, AD | P3 |

---

## 2. Shared patterns

Design these once per app and reuse them. "Mobile" always means the native app.

### 2.1 List screen

**Web:** title with total count and a primary button; a filter bar; a table with sortable headers, 20 rows per page and a row click that opens the detail. Active filters appear as removable chips.

**Mobile:** search on top, filter chips that scroll sideways, "Filters" opens a bottom sheet, cards instead of rows, more cards load on scroll, floating `+` when the user may create.

### 2.2 Detail screen

**Web:** header (title, status badge, key facts, actions), then main content in two thirds and a side panel in one third. Tabs hold related records.

**Mobile:** the same header, sections stacked, tabs become a scrolling segmented control. The main action sits in a bar at the bottom; the others are behind "⋯".

### 2.3 Form

- Short forms (up to 6 fields): dialog on web, bottom sheet on mobile. Longer ones: a full page with sections or steps.
- Errors appear under the field. A summary appears on top if the field is out of view.
- Duplicate VIN, plate, email or location name is only known after submitting, so draw that server error under the field.
- Leaving with unsaved input asks for confirmation.

### 2.4 Pickers

| Picker | Row shows | Notes |
|---|---|---|
| Vehicle | Photo, name, plate, status, price | Car / Motorcycle switch. Reservations: available only. Sales: anything not sold |
| Client | Name, phone, email | "Create new client" at the bottom |
| Employee | Name, position, role | Active only. "Assign to me" shortcut |
| Location | Name, free slots | Hide or disable full ones |

### 2.5 States every screen needs

| State | Show |
|---|---|
| Loading | Skeletons shaped like the content |
| Empty, nothing exists | One line of explanation and the create button, if allowed |
| Empty, filters match nothing | "No vehicles match these filters" and "Clear filters" |
| Error | Message, Retry, and the request ID in small text |
| No access (403) | "You don't have access to this record". Do not sign the user out |
| Not found (404) | "This record no longer exists" and a link to the list |
| Session expired (401) | Sign-in, then return to the same page |
| Changed by someone else (409) | "This record changed. Reload to see the latest" |
| Read only | Hide actions; do not show disabled forms |

### 2.6 Confirmations

| Action | Dialog must say |
|---|---|
| Delete anything | What is deleted, and that it cannot be undone |
| Cancel reservation | The vehicle becomes available again |
| Record sale | Vehicle, client, price, commission; the vehicle becomes sold and read-only |
| Delete sale (SA) | The vehicle becomes available, the ledger row is removed, the reservation is cancelled |
| Change roles or permissions | Who and what; typed confirmation |

### 2.7 Delete is often blocked

Explain why, and offer the alternative.

| Record | Blocked when | Offer |
|---|---|---|
| Vehicle | Reserved or sold, or has transactions | Maintenance |
| Client | Open inquiries or an active reservation | Set inactive |
| Employee | Has sales or tasks, or is the last super admin | Deactivate |
| Location | Contains vehicles | Move the vehicles first |
| Model | Used by vehicles | – |
| Task | Done | – |
| Lead | Closed, and its vehicle was sold | – |
| Sale | Another transaction for the vehicle was recorded on or after the sale date | Remove that transaction first |

---

## 3. Sign-in and account

**A1 Sign in.** Email, password, "Forgot password?". The mobile app adds "Keep me signed in" (30 days from the last use) and, on later starts, an unlock screen with Face ID or fingerprint. No sign-up link, no social login. States: wrong email or password (one shared message), account inactive ("contact your administrator"), too many attempts ("try again in N seconds").

**A2 Forgot password.** Email only. The result is always the same: "If that email belongs to an account, a reset link has been sent." The link lasts 30 minutes.

**A3 Reset password / accept invitation.** New password (8–128 characters) and confirmation. Two versions of the text: "Reset your password" and "Welcome, set your password". State: link expired or already used.

**A4 My profile and security.** Photo, name and phone are editable. Email, position and roles are read-only. Change password (current and new; signs out other devices). "Sign out of all devices". Light/dark theme. In the mobile app also: biometric unlock on/off and push notifications on/off. On the web: the list of phones that receive push notifications, with "Remove".

---

## 4. Dashboards

The backend chooses the dashboard by role. Admins and super admins can switch between all five. Every number should open the matching list. Data can be up to 5 minutes old, so add a refresh button. Draw a "not available" state (`—`) for figures without a value.

**D1 Sales**
- KPIs: active leads · active reservations · sales this month · commission this month
- To do: "4 leads waiting for a response" · "3 follow-ups due today, 6 this week" · "1 reservation expiring in 3 days"
- Monthly target ring, with a "No target set" version · my leads by status · my sales by month
- Available vehicles: total, new in the last 30 days, up to 5 cards

**D2 Inspector**
- Main card: "12 vehicles need inspection, 5 of them overdue" → I1
- My appointments: inspections scheduled today and this week
- KPIs: completed this month · total completed · pass rate · average repair cost
- My tasks: total, high priority, due today · vehicles in maintenance · failed inspections
- Recent car inspections · vehicles needing inspection by location

**D3 Store manager**
- KPIs: locations · occupancy (used / total, %) · in maintenance · moved today
- Capacity alerts: near full, underused · vehicles by location and by status · latest 5 movements
- Average days from purchase to sale, with the fastest and slowest category

**D4 Finance**
- KPIs: revenue · expenses · net profit · margin (all time) · unpaid deposits
- Budget bar, with a "No budget set" version · average profit per vehicle · best body type
- Latest 5 transactions · recent sale prices. Purchase price, profit and margin per vehicle appear only when an admin opens this dashboard

**D5 Admin**
- Alert strip: expiring reservations, vehicles due for inspection, locations almost full
- KPIs: available vehicles · active leads · active reservations · revenue this month · sales this month
- Revenue by month · stock by status and type · vehicles in stock over 60 days · top 5 sellers this month · recent sales

**Mobile, all roles:** greeting, KPIs in a 2 × 2 grid, the to-do card, then one chart. Move the rest lower.

---

## 5. Vehicles

### V1 Vehicle list

Cars and motorcycles are separate lists with the same layout, joined by a switch at the top.

- **Web columns:** photo · name (year, make, model, variant) with VIN below · plate · status · mileage · location · selling price · days in stock. A table / grid toggle is useful.
- **Admins also get** a purchase price column. No other role has it, not even as an empty column.
- **Filters, combine freely, same for both:** VIN, status, location, make, model, year range, price range. Motorcycles also have one search box over VIN, plate, make and model.
- **Mobile card:** photo on the left; name, plate, mileage, price and status badge on the right.
- **Actions:** Add vehicle (SA, AD, SM).

### V2 Vehicle detail

- **Header:** photo gallery, name, plate, status, selling price, location, days in stock.
- **Facts:** VIN, colour, mileage, engine, fuel, transmission, body type; from the model: new price.
- **Admins only:** purchase price and margin, in a separate "Cost" block.
- **Motorcycle extras:** previous owners, insurance and pollution certificate expiry (red when expired), financed and accident flags, minimum price, spec groups.

| Tab | Content | Hide for |
|---|---|---|
| Overview | Specs, features, description (motorcycles) | – |
| Inspections | Latest result on top, history, "New inspection" | – |
| Movements | Timeline: from → to, who, when | – |
| Documents | RC, insurance and other files | – |
| Similar | Up to 5 vehicles with "87% match" and the reason. Hide when unavailable | – |

There is no endpoint for the leads, reservations or transactions of one vehicle, so do not add those tabs.

| Status | Main action | Other actions |
|---|---|---|
| Available | Create reservation (SL, AD, SA) | New lead, new inspection, move, maintenance, edit, delete |
| Reserved | – | Edit, move, new lead, new inspection. Text: "Reserved: cancel the reservation or complete the sale to change status" |
| Maintenance | Mark available (SM, AD, SA) | Edit, move, new lead, new inspection, delete |
| Sold | None | Read only |

### V3 Add / edit vehicle

Six steps with a progress bar on both platforms: **Model** (make → model → variant; admins can add a missing model) → **Identity** (VIN with a 17-character counter, plate, year, colour) → **Condition and specs** → **Price** → **Photos and documents** → **Location and review**.

Motorcycles have about 30 optional spec fields: collapse them by group. When editing, show all sections on one page with an anchor menu. The price step asks for purchase and selling price. Admins see the live margin. For store managers the purchase price is entry only: when they edit a vehicle later, leave the field out (the saved value stays). On mobile, the photo step opens the camera.

### V4 Move vehicle

Current location on top, then a list of other locations with capacity bars. Full ones are disabled. One tap to choose, one to confirm. The action takes no reason or note.

---

## 6. Inspections

**I1 To inspect.** Cars in stock with no inspection in the last 365 days, oldest stock first. Show photo, name, plate, location, days in stock and an "Inspect" button. The period can be changed. This list covers **cars only**; motorcycles have "Failed", "Needs repair" and "Accident history" lists instead. To plan an inspection, create a calendar event of type `INSPECTION` with the inspector as attendee.

**I2 Inspection history.** Vehicle, date, inspector, result, repair cost. Separate Car and Motorcycle tabs. Date range filter; motorcycles also by condition.

**I3 New inspection.** The most important mobile screen: one hand, outdoors, large targets.

| Step | Car | Motorcycle |
|---|---|---|
| 1 Vehicle | Pick or arrive pre-selected | Same |
| 2 Checklist | Notes for exterior, interior, mechanical, electrical | Rate engine, transmission, suspension, brakes, tyres, electrical and body: Excellent / Good / Fair / Poor |
| 3 Photos | Camera, several shots, upload progress, retry | Same |
| 4 Repairs | Accident history, repairs needed, cost | Accident and repair switches, notes, cost |
| 5 Result | Pass / Fail | Overall condition (required), Pass / Fail |

After saving a failed inspection: "Store managers have been notified." Offer "Move to maintenance" only to users who can edit vehicles. On web, use one page with two columns: form and photos.

**I4 Inspection detail.** Result banner, conditions, photo grid with full-screen view, PDF report, inspector and date. Edit: IN, AD, SA.

---

## 7. Locations and vehicle models

**S1 Locations.** Cards with photo, name, address, capacity bar (cars and motorcycles in two shades), free slots, contact. Amber from 80 %, red when full.

**S2 Location detail.** Capacity summary, contact with call button, Cars and Motorcycles tabs that reuse the vehicle list. Edit: SA, AD, SM. Delete: SA, AD, only when empty.

**M1 Vehicle models.** Two tabs. Search by make, model, fuel and body or vehicle type. Add and edit in a dialog (SA, AD).

---

## 8. Clients

**C1 Clients.** Name, phone, email, city, purchases, last purchase, status. One search box (name, email, phone), **or** a status filter; they cannot be combined. Optional "Top buyers" view. Mobile cards have a call button.

**C2 Client detail.** Profile with call and email buttons, total purchases and last purchase. Tabs: Leads · Reservations · Purchases · Appointments · Documents. Hide the tabs a role cannot open: inspectors see no leads, reservations or purchases; finance sees no leads; store managers see leads only. Actions (SL, AD, SA): new lead, new reservation, edit, set inactive.

---

## 9. Leads (inquiries)

### L1 Leads

- **Columns:** score chip (Hot 82) · client · vehicle (photo and name) · type · status · assigned to · follow-up date (red when late) · created.
- **Filters, combine freely:** assignee ("Mine" as a quick switch), follow-up due, status, client, created date range.
- **Board view, optional:** columns Open / In progress / Responded / Closed. Only forward moves are allowed. Dropping on Responded asks for the response.
- **Scores** load after the list, so show a small placeholder first. Hide the column when AI is unavailable. Scores cannot be used to sort the whole list, only the visible page.
- **Mobile card:** score, client, vehicle, first line of the message, time.

### L2 Lead detail

- **Main:** the client's message, the response (editor or text), attachments.
- **Side:** client card with call button; vehicle card with price and status; assignee; follow-up date with "Tomorrow", "In 3 days" and "Next week" shortcuts; score with six bars for the breakdown.

| Status | Main action | Others |
|---|---|---|
| Open | Convert to reservation | Start working, assign, edit, close |
| In progress | Convert to reservation | Write response, mark responded, assign, close |
| Responded | Close | Edit, assign. Note: "Answered leads cannot be converted" |
| Closed | None | Read only |

If the vehicle is no longer available, replace Convert with the reason and a link to similar vehicles.

**Convert dialog:** vehicle and client summary, deposit amount (required), expiry (default in 7 days), notes. On success, go to the new reservation.

### L3 New lead

Client (or create one inside the form), vehicle, type as chips, message, assignee, follow-up date. Target under 30 seconds on a phone.

---

## 10. Reservations and sales

Store managers see reservations read-only: they hold the vehicle and hand it over.

**R1 Reservations.** Tabs: Active · Expiring soon · Completed · Expired · Cancelled. Columns: vehicle, client, deposit (amount and paid / unpaid), reserved on, expires in, status. Countdown turns amber under 3 days and red under 24 hours.

**R2 Reservation detail.** A progress line at the top: Reserved → Deposit paid → Sold. Then vehicle, client, dates, deposit, notes, documents.

| Situation | Main action | Others |
|---|---|---|
| Confirmed, deposit unpaid | Mark deposit paid (SL, FI, AD, SA) | Extend expiry, edit, cancel |
| Confirmed, deposit paid | Complete sale (SL, AD, SA) | Mark unpaid, extend expiry, edit, cancel |
| Fulfilled, expired, cancelled | None | Read only. For expired or cancelled, offer "Reserve again" if the vehicle is available |

**Complete sale dialog:** seller (defaults to me), price (listed price filled in), commission (5 %), payment method, then a summary. Show the difference to the listed price as the user types.

New reservation: vehicle (available only), client, expiry, deposit amount, paid switch, notes.

**X3 New sale.** Vehicle, client, seller (defaults to me), date, price, payment method, commission rate, documents. For sales without a reservation, or when documents are attached. A live summary shows listed price, difference, commission and, for motorcycles, a warning below the minimum price. End with a review step and a success screen linking to the sale.

**X1 Sales.** Columns: date, vehicle, client, seller, price, commission, payment method. Date range filter. Revenue and commission totals for SA, AD, FI only.

**X2 Sale detail.** Price breakdown, vehicle, client, seller, documents, and the ledger row for SA, AD, FI. Edit: SA, AD; the vehicle cannot change. Delete: SA.

---

## 11. Transactions

**F1 Transactions.** Summary cards for the chosen period (totals by type, sales by payment method, count), then a table: date, type, vehicle (or "General"), vendor or description, method, amount, receipt icon. Filters combine: type, method, date range. Quick ranges: this month, last month, this year.

**F2 New / edit transaction.** Type (without Sale), amount, date, vehicle (optional: leave it empty for rent, salaries and other overheads), method, vendor, description, receipt. On mobile, start with a photo of the receipt. Sale rows are locked: "Created by sale #42" with a link.

---

## 12. Tasks and calendar

**T1 Tasks.** Board (To do / In progress / Review / Done) and list views. Card: title, priority, due date (red when overdue), assignee, tags. Filters: mine / all, assignee, priority, due date, text. Assignees can only move their own cards forward as far as Review; managers can move any card. Other cards are not draggable. Each column shows "+N more" when cut off.

*Mobile:* one status at a time with tabs, "My tasks" by default. Change status with a button, not by dragging.

**T2 Task detail.** Side drawer on web, full screen on mobile. Title, description, status, priority, due date, assignee, creator, tags, attachments. Assign and unassign: SA, AD, SM.

**K1 Calendar.** Month, week and day views on web; agenda list with a week strip on mobile. Colour by event type. Event form: type, title, start, end, vehicle (optional), client, attendees, place, notes. A test drive does not reserve the vehicle, so show other bookings of that vehicle on the same day if you load them.

---

## 13. Notifications

**N1 Notifications.** Bell with unread count. Dropdown on web with the latest items and "Mark all as read"; a full page for the rest. Group by day; icon by event type, colour by severity (info, warning, critical); tapping opens the record and marks it read. On the web new items arrive live: show a toast. In the mobile app they arrive as push notifications, also when it is closed; opening one marks the inbox item read.

**N2 Preferences.** A table of events by channel (in-app, email, push) with switches. Push is on by default for everyone who uses the mobile app; email is off. Below: immediate or digest, and quiet hours with a time zone. List only the events that are really sent ([DATA_CONTRACT.md](DATA_CONTRACT.md#10-notifications)).

---

## 14. Administration

Web only.

**E1 Employees.** Name, email, roles, position, department, status, last sign-in. Filters: name or email, role, status. "Add employee": the password is optional; without one they receive an invitation.

**E2 Employee detail.** Profile and status, then tabs:

| Tab | Content | Who can change it |
|---|---|---|
| Performance | Sales, revenue, commission, average price for a period | – |
| Roles | Assigned roles, add and remove | AD, SA. Only SA for Admin and Super admin |
| Extra permissions | Permissions beyond the role, who granted them and why | SA |
| Data access | Limits by location, department or own records | AD, SA |

Nobody can change their own access: show those tabs read-only on your own record. Super admin accounts are editable only by a super admin.

**P1 Roles and permissions.** Read-only matrix of 75 permissions by 6 roles, grouped by module, with search.

**G1 Audit log.** Time, person, category, action, level, details. Filters: category, level, action, person, record. There is no date filter. Highlight Critical.

**G2 Notification templates.** Name, channel, subject, text with highlighted `{{placeholders}}` and a preview. Delete: SA.

**Sharing one record.** On cars, clients, leads, reservations, sales and transactions, SA and AD get "Share access": pick an employee or role, choose Read, Write or Admin, give a reason. A dialog is enough.
