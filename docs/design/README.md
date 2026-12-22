# WheelShift Pro: Design Brief

Everything needed to prototype the two WheelShift Pro clients without reading the backend code: the **web app** (Next.js) and the **mobile app**, a separate native app for Android and iOS. Both use the same API.

Checked against the code on 22 December 2026. When the backend changes, the code wins.

For building the real clients later, use [FRONTEND_IMPLEMENTATION_PLAN.md](../FRONTEND_IMPLEMENTATION_PLAN.md) (endpoints, errors, permissions). Where the two disagree, use this set.

| File | Use it for |
|---|---|
| **This brief** | What the product is, who uses it, navigation, main flows, backend limits, decisions to make |
| [SCREENS.md](SCREENS.md) | Every screen: content, actions, states, web layout and mobile app layout |
| [DATA_CONTRACT.md](DATA_CONTRACT.md) | Every field: type, required or not, validation, display format, enums |
| [sample-data.json](sample-data.json) | Realistic mock records in the exact API shape, ready to import into a prototype |

**With an AI design tool** (v0, Figma Make, Claude and others): give it this brief, the section of SCREENS.md for the screen you want, the matching section of DATA_CONTRACT.md, and the sample data. One screen at a time works better than the whole product at once.

---

## 1. The product

WheelShift Pro is an internal tool for a **used car and motorcycle dealership**. It follows a vehicle from purchase, through inspection and storage, to lead, reservation, sale and ledger.

What that means for the design:

- **Only employees use it.** Clients are records, not users. There is no public storefront, client portal or self-registration.
- **One dealership, several locations.** There is no company switcher.
- **Six roles** share each app. Each sees a different menu, dashboard and set of buttons.
- **It is a working tool.** Dense tables, quick filters and clear status matter more than marketing visuals.
- **The setting is India.** Seed data uses Bangalore locations, rupees and Indian number plates.

---

## 2. Who uses it

| Role | Main job | Lands on | Best device |
|---|---|---|---|
| **Sales** | Answer leads, reserve vehicles, close sales | Own leads, target, commission | Phone and desktop |
| **Inspector** | Inspect vehicles in the yard, take photos | Cars needing inspection | Phone |
| **Store manager** | Add vehicles, move them, watch capacity | Capacity and movements | Phone and desktop |
| **Finance** | Record money in and out, confirm deposits | Revenue, expenses, profit | Desktop |
| **Admin** | Oversee everything, manage staff | Business overview | Desktop |
| **Super admin** | Admin, plus deletes and special permissions | Business overview | Desktop |

"Phone" means the mobile app, "desktop" the web app. It is a recommendation based on the work, not something the backend defines.

---

## 3. What each role can do

**Full** = create, edit and the module's main actions · **View** = read only · **–** = hide from the menu

| Module | Super admin | Admin | Sales | Inspector | Finance | Store manager |
|---|:--:|:--:|:--:|:--:|:--:|:--:|
| Dashboard | All five | All five | Own | Own | Own | Own |
| Cars and motorcycles | Full | Full | View | View | View | Full, no delete |
| Vehicle models | Full | Full | View | View | View | View |
| Storage locations | Full | Full | View | View | View | Edit only |
| Inspections | Full | Full | View | Create, edit | View | Create only |
| Clients | Full | Full | Full, no delete | View | View | View |
| Inquiries (leads) | Full | Full | Full, no delete | – | – | View |
| Reservations | Full | Full | Full | – | View, mark deposit | View |
| Sales | Full | Full, no delete | Create, view | – | View | – |
| Transactions | Full | Create, view | – | – | Create, edit | – |
| Tasks | Full | Full | Create, own tasks | Create, own tasks | Create, own tasks | Full |
| Calendar | Full | Full | Full | View | View | Full |
| Notifications, profile | Own | Own | Own | Own | Own | Own |
| Vehicle purchase price | View, edit | View, edit | – | – | – | Enter only |
| Employees | Full | Full | – | – | – | – |
| Access control | Full | Partial | – | – | – | – |
| Audit log | View | View | – | – | – | – |

**Purchase price is for admins only.** The API leaves it out of every response for the other roles, together with the figures that would reveal it (a vehicle's profit and margin), so those roles have no field, column or sort for it. Store managers type it in when they add a vehicle, but do not see it again afterwards.

These are defaults. A super admin can grant one employee an extra permission, so the real app decides from the `permissions` list, not the role name.

An employee can also be limited to certain records, for example one location. Lists and totals then contain only those records. Opening anything else returns "no access", so design that state for every detail page.

---

## 4. Navigation

### Web: collapsible sidebar and top bar

```
Dashboard
INVENTORY    Cars · Motorcycles · Inspections · Locations · Vehicle models
CUSTOMERS    Leads · Clients
SALES        Reservations · Sales
FINANCE      Transactions
WORK         Tasks · Calendar
ADMIN        Employees · Access control · Audit log · Notification templates
```

Hide groups the role cannot open. Top bar: quick create (`+`), notification bell with unread count, profile menu, light/dark switch.

There is **no global search endpoint**. Either leave it out, or design one that searches cars, motorcycles and clients separately.

### Mobile app: bottom tabs, different per role

| Role | Tab 1 | Tab 2 | Centre `+` | Tab 4 | Tab 5 |
|---|---|---|---|---|---|
| Sales | Home | Leads | New lead, client, reservation, event | Vehicles | More |
| Inspector | Home | To inspect | New inspection | Tasks | More |
| Store manager | Home | Vehicles | Add vehicle, move vehicle | Locations | More |
| Finance | Home | Transactions | New transaction | Reservations | More |
| Admin, super admin | Home | Vehicles | New lead, client, vehicle, task | Leads | More |

"More" holds the remaining modules, notifications, profile and sign-out. Access control, audit log, employees, vehicle models and templates exist on the web only.

### What makes the mobile app its own product

It is a native app, not the website on a small screen. Design it with native patterns: iOS and Android navigation bars, sheets and date pickers, swipe back, and the Android back button.

| Topic | Behaviour |
|---|---|
| **Sign-in** | "Keep me signed in" lasts 30 days from the last use. Offer Face ID or fingerprint to unlock the app; that check happens on the phone, not on the server |
| **Push notifications** | Work with the app closed. Tapping one opens its record. Ask for permission after the first sign-in, with one line on why |
| **Camera** | Vehicle, inspection and receipt photos start in the camera, not in a file picker |
| **No connection** | The backend has no offline mode. Show the last loaded data with a banner, and keep unsaved forms on the phone |
| **Calls and maps** | Phone numbers open the dialler, location addresses open the maps app |
| **Links in emails** | Password links open the website, so the app needs no reset screen |

---

## 5. Core flows

### 5.1 Lead to sale (the most important prototype)

```mermaid
flowchart LR
    A[New lead<br/>OPEN] --> B[Assigned, working<br/>IN PROGRESS]
    B -->|"Convert + deposit amount"| C[Reservation<br/>CONFIRMED]
    A -->|"Convert + deposit amount"| C
    C -->|"Mark deposit paid"| D[Ready to sell]
    D -->|"Convert to sale"| E[Sale recorded]
    B --> R[Answered<br/>RESPONDED] --> X[CLOSED]
    C -->|"Cancel or expiry date passes"| F[Vehicle available again]
```

1. A client asks about one vehicle. Sales creates the lead, assigns it and sets a **follow-up date**. AI gives it a score from 0 to 100.
2. **Convert to reservation** asks for a deposit amount (required), expiry (default 7 days) and notes. The vehicle becomes `RESERVED`.
3. Sales or finance **marks the deposit paid**.
4. **Convert to sale** (seller, price, commission, payment method) needs a confirmed reservation with the deposit paid. Until then show the button disabled with that checklist.
5. The backend then marks the vehicle `SOLD`, frees its parking slot, updates the client's purchase count, adds the ledger row and notifies finance.

Three rules change the design:

- **Convert to sale accepts the agreed terms.** One "Complete sale" button opens a short form with the price (pre-filled with the listed price), commission (5 %) and payment method. All three can be changed.
- **An answered lead cannot be converted.** Conversion works only from `OPEN` or `IN_PROGRESS`. Warn before a user marks a lead `RESPONDED`: "You will no longer be able to convert it". A reservation can still be created from the vehicle.
- **After conversion the lead stays `IN_PROGRESS`.** Prompt the user to close it.

### 5.2 Vehicle intake

Choose the model (make → model → variant) → identity (VIN, plate, year, colour) → condition and specs → price → photos and documents → location → save. The vehicle starts `AVAILABLE`, or `MAINTENANCE` if chosen.

### 5.3 Inspection in the yard (mobile app)

Open "To inspect" → choose the vehicle → rate each area → take photos → repairs and cost → pass or fail → submit. A failure notifies store managers. The backend has no drafts and no offline support, so keep unsaved input on the device.

### 5.4 Move a vehicle

Vehicle → Move → choose a location with free space → confirm. It happens immediately, with no approval step, and appears in the movement history.

### 5.5 New employee

Admin creates the employee without a password → the employee gets an email link valid for 72 hours → sets a password at `/set-password` → signs in. Assign roles straight after creating: an employee without a role sees almost nothing.

---

## 6. Status rules

Users choose only the changes marked **user**. The rest happen as a result of another action.

| Record | Allowed changes |
|---|---|
| **Car** | `AVAILABLE` ⇄ `MAINTENANCE` (user) · `RESERVED` through a reservation · `SOLD` through a sale. Sold cars are read-only |
| **Motorcycle** | Any change between statuses except `RESERVED` and `SOLD` (user) · those two work as for cars |
| **Inquiry** | `OPEN` → `IN_PROGRESS` → `RESPONDED` → `CLOSED` (user) · `OPEN` or `IN_PROGRESS` → `CLOSED` (user) · `RESPONDED` needs a written response · `CLOSED` is final |
| **Reservation** | Starts `CONFIRMED` · Cancel (user) → `CANCELLED` · expiry date passes → `EXPIRED` · sale → `FULFILLED`. Nothing currently creates `PENDING` |
| **Task** | Assignee: `TODO` → `IN_PROGRESS` → `REVIEW` (user) · managers and admins: any status · others: none |

Detail pages for cars, motorcycles, inquiries, reservations and tasks return `allowedActions`, the exact buttons to show: `EDIT`, `DELETE`, `MOVE`, `ASSIGN`, `CANCEL`, `CREATE_RESERVATION`, `CREATE_INQUIRY`, `CREATE_INSPECTION`, `CONVERT_TO_RESERVATION`, `CONVERT_TO_SALE`, `MARK_DEPOSIT_PAID`, `MARK_DEPOSIT_UNPAID`, `SCORE_LEAD` and `CHANGE_STATUS:<status>`. List rows do not include it, so keep row menus to safe actions such as Open.

---

## 7. Backend limits to design around

The gaps found while writing this set were fixed on 22 December 2026 (branch `feat/frontend-api-gaps`): vehicle name and photo on every card, test drives that no longer reserve the car, transactions and events without a vehicle, combined motorcycle filters, "assigned to me" and follow-up filters for leads, roles in the employee list, notification severity, push notifications, long mobile sessions, reservations for store managers, and dashboard figures that used to be empty.

What still applies:

| Limit | Design for it |
|---|---|
| No single search across cars, motorcycles and clients | Three searches, or one screen with three result groups |
| Leads, reservations and transactions **of one vehicle** cannot be listed | No such tabs on the vehicle page |
| Lead scores cannot sort the whole list | Show the score; sort only the visible page |
| Payments have no due date; moves need no approval; time spent in maintenance or on an inspection is not recorded | No "overdue payments", "pending transfers" or duration widgets |
| No offline mode and no drafts on the server | Keep unsaved input on the device |

Also not in the backend, so leave them out: comments, chat, invoices or PDF generation, exports, saved filters, bulk actions, barcode or VIN scanning, EMI calculator, supplier records, multiple currencies or languages, and recurring events.

---

## 8. Decisions

Already decided:

- **Mobile is a separate native app**, not a responsive website. The web app still needs a tablet layout.
- **Purchase price is visible to admins only**, enforced by the API.

Still open:

| Decision | Suggested default |
|---|---|
| May **Finance** see the amount of a ledger row of type *Purchase*? It is the price paid for a vehicle, and Finance records it | Yes. Finance cannot do the bookkeeping without it |
| Is **rupee** the currency? | Yes, `₹` with Indian grouping (`₹5,19,000`) |
| Colours, logo and font: the backend defines none | Use the look below until there is a brand |

### Starting look

- **Style:** neutral grey surfaces, one accent colour, status colours only for status. 10 px corner radius.
- **Type:** a neutral sans-serif on the web (Inter or Geist), the system font in the mobile app; tabular numbers for money and mileage; monospace for VIN and number plates.
- **Status:** always colour **and** text, never colour alone.
- **Web breakpoints:** 768 (tablet), 1280 (desktop), 1536 (wide).
- **Mobile frames:** 390 × 844 (iPhone), 412 × 915 (Android).
- **Accessibility:** 4.5:1 text contrast, visible focus, 44 px touch targets.

---

## 9. Suggested prototype order

1. App shell, sign-in, and the Sales dashboard
2. Vehicle list and detail (cars, then the motorcycle variant)
3. Leads → reservation → sale, the full flow in §5.1
4. Mobile app: inspector flow (§5.3), sales leads, moving a vehicle, opening a push notification
5. Clients, tasks, calendar
6. Finance and the other four dashboards
7. Locations, employees, access control, audit log, settings

Steps 1–3 for the web plus step 4 for the mobile app are enough to test the idea with real users.
