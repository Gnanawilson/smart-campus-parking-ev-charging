# Smart Campus Parking and EV Charging Management System

Final year project by Wilson. Target completion: **3 January 2027**.

A smart system for campus parking and EV charging, used by **students, staff and admin**, each with a specific ID (`STU-…`, `STF-…`, `ADM-…`).

## Features

- Registration for new students/staff (unique campus ID + vehicle) and an editable profile page
- **Visual campus slot map** — Block A, Block B, Library and Hostel positioned like a real campus layout (main road, ring road, main gate, building labels), every slot a coloured parking bay (green available, amber booked, red occupied, grey maintenance; ⚡ EV, ♿ accessible, 🛵 two-wheeler, ⭐ smart pick), zone occupancy % and free counts, legend, tap a green slot to book, tap any other slot to see exactly why it is blocked; colours update in real time (SSE) in LIVE mode and from sample data in DEMO mode, with a slot-list view as the alternative
- Live parking availability with zone filters (All / Block A / Block B / Library / Hostel, honest available/total counts) and a real-time slot grid
- **Real-time availability stream** (`GET /api/parking/availability/stream`, Server-Sent Events) — every booking, check-in, check-out or cancel pushes an event after the database commit, so all open windows refresh their slot grid instantly without reloading; polling (10s) is only a fallback while the stream is down, and a slot taken in another window closes your booking sheet with a clear message
- Parking slot booking with QR pass, check-in/check-out and overstay fines
- EV charger booking with charging sessions: estimate kWh/cost before booking, start/stop charging, and pay only for the kWh actually delivered (power x hours x 0.8 utilisation, capped at 40 kWh; stopping a Park + Charge bundle frees the charger but keeps the parking slot)
- **Charger fault reporting** — any user reports a charger fault (type + description) from the EV Charge page; an idle charger immediately goes to MAINTENANCE so nobody books a broken charger, admin is notified, and resolving the last open report in the admin dashboard returns it to AVAILABLE with a notification to the reporter
- **Park + Charge bundle** — book parking and charging together, with a suggested charging window based on departure time
- **Smart slot recommendation** (`GET /api/parking/recommendation`) — scores every free slot from live data (EV-bay match for the user's saved vehicle, free charger in the zone, distance, zone availability, price), never recommends staff bays to students, and explains the pick in plain words with a score and alternatives
- **Accessible-bay permit** — accessible (♿) bays can be booked only by users who switch on "I need an accessible bay" in their Profile; the rule is enforced in the backend booking service (not only hidden in the UI), tapping an accessible bay without a permit explains why on the campus map, and the smart recommendation prefers an accessible bay for permit holders while never offering one to anyone else
- **Slot waitlist** — tap a booked/occupied slot on the campus map and join its queue (`POST /api/waitlist/{slotCode}`, position shown in "My waitlist"); when the slot frees up — booking cancelled, check-out, or no-show auto-release — the first person in the queue is notified first and can book it, booking the slot closes your own waitlist entry, and the same staff/accessible-permit/vehicle-size rules as booking apply (a free slot says "book it directly", maintenance slots cannot be waitlisted)
- **No-show auto-release** — a booking not checked in within 15 minutes becomes NO_SHOW automatically (checked every minute), the slot/charger is freed, the user is notified and open maps recolour instantly; peak/off-peak pricing (9–11 AM peak rate)
- **Payments + receipts** — pay for a booking from My Bookings with a simulated campus wallet / UPI / card / Razorpay test method; the backend charges booking amount + any overstay fine, rejects a second payment for the same booking (409, no double charge) and cancelled/no-show bookings, saves the receipt with a transaction ID, and My Bookings shows PAID status plus full payment history
- Notifications, and an admin dashboard with analytics
- **Availability prediction** (`GET /api/parking/prediction`) — next-hour predicted free slots per zone from live occupancy plus a time-of-day peak factor (free now + expected departures − expected arrivals), with filling/easing/steady trend, confidence and a plain-English reason, shown on the campus map and home page; DEMO mode runs the same model on sample data and labels it as demo
- **Green Points + eco impact** (`GET /api/green/summary`) — points, level (Seed/Bronze/Silver/Gold/Platinum) with progress to the next level, campus rank, top-5 leaderboard, and a CO₂-saved estimate from completed charging sessions (kWh × 0.55 kg/kWh, labelled as an estimate)

## Tech stack

- **Frontend:** React + Vite Progressive Web App (installable on phones, works as web + mobile)
- **Backend:** Java 17, Spring Boot 3, Spring Security + JWT, Spring Data JPA
- **Database:** MySQL 8 (H2 in-memory for the zero-setup dev profile)

## Project structure

```text
frontend/    React PWA (login, live availability, booking, EV charging, admin)
backend/     Spring Boot REST API (auth, parking, chargers, bookings, payments, notifications, admin)
database/    MySQL schema + seed data (schema.sql)
docs/        Project plan and 14-day schedule
```

## Run it

### Frontend (works standalone with demo data)

```bash
cd frontend
npm install
npm run dev        # http://localhost:5173
npm run build      # production build into frontend/dist
```

Start the backend first (below), then the frontend. The Vite dev server
proxies `/api` to `http://localhost:8080`, so no CORS setup is needed.
The app always shows which data you are seeing:

- 🟢 **LIVE mode** — real data from the Spring Boot backend (JWT login,
  live slots/chargers, bookings, notifications and admin stats saved in
  the database, refreshed every 30 seconds).
- 🟡 **DEMO mode** — only when the backend is unreachable; rich built-in
  sample data so the UI still demos on its own.

A wrong password or a booking conflict is shown as a real error message —
it never silently falls back to demo data.

### Backend

Requires JDK 17+ and Maven.

```bash
cd backend

# Option 1: zero-setup dev mode (in-memory H2 database, seeded demo data)
mvn spring-boot:run -Dspring-boot.run.profiles=dev
# Windows PowerShell (quote the property):
#   mvn spring-boot:run "-Dspring-boot.run.profiles=dev" 

# Option 2: MySQL (create the schema first, or let Hibernate create tables)
#   mysql -u root -p < ../database/schema.sql
DB_URL=jdbc:mysql://localhost:3306/campus_parking DB_USERNAME=root DB_PASSWORD=yourpassword \
  mvn spring-boot:run
```

The API runs on `http://localhost:8080`. Demo data (users, zones, slots,
chargers) is seeded automatically on first start.

### Demo login IDs (password: `demo123`)

| Role    | Campus ID      |
| ------- | -------------- |
| Student | `STU-2026-001` |
| Staff   | `STF-2026-001` |
| Admin   | `ADM-001`      |

The role is detected from the ID prefix. Login as admin to see the
occupancy / revenue / peak-hours dashboard.

New students and staff can use the **Register** tab on the login page
(campus ID, name, role, department, contact, vehicle details, password).
Registration needs the live backend — it never creates a fake demo account,
and a duplicate campus ID or vehicle number is shown as a clear error.
Admin accounts cannot be self-registered. After login, the **Profile** tab
shows the saved details and vehicle; name, department, email, phone and
vehicle can be edited and saved to the database, while campus ID, role and
Green Points stay fixed.

## API overview

| Method | Endpoint                      | Purpose                                  |
| ------ | ----------------------------- | ---------------------------------------- |
| POST   | `/api/auth/register`          | Register with a specific campus ID       |
| POST   | `/api/auth/login`             | Login, returns JWT                       |
| GET    | `/api/auth/me`                | Current user profile (with vehicle)      |
| PUT    | `/api/auth/me`                | Edit my profile (ID/role stay fixed)     |
| GET    | `/api/health`                 | Public liveness probe (Live/Demo banner) |
| GET    | `/api/parking/zones`          | Zones with live slot grid                |
| GET    | `/api/parking/recommendation` | Smart slot pick for the logged-in user   |
| GET    | `/api/parking/prediction`    | Next-hour free-slot prediction per zone  |
| GET    | `/api/green/summary`         | Green Points, level, rank, CO₂ est., leaderboard |
| GET    | `/api/chargers`               | EV chargers and status                   |
| POST   | `/api/chargers/{code}/fault-reports` | Report a charger fault            |
| GET    | `/api/chargers/fault-reports/my`     | My fault reports                  |
| GET    | `/api/admin/fault-reports`    | All fault reports (admin)                |
| POST   | `/api/admin/fault-reports/{id}/resolve` | Resolve fault, free charger (admin) |
| GET    | `/api/charging/estimate`      | Estimated kWh + cost for a charger/time  |
| GET    | `/api/charging/my`            | My charging sessions                     |
| POST   | `/api/charging/{bookingId}/start` | Start charging (also checks in)      |
| POST   | `/api/charging/{bookingId}/stop`  | Stop charging, bill actual kWh       |
| POST   | `/api/bookings`               | Book parking / EV / Park+Charge bundle   |
| GET    | `/api/bookings/my`            | My bookings                              |
| POST   | `/api/bookings/{id}/check-in` | QR check-in                              |
| POST   | `/api/bookings/{id}/check-out`| Check-out (overstay fine if late)        |
| POST   | `/api/bookings/{id}/cancel`   | Cancel and release the slot              |
| POST   | `/api/payments`               | Pay amount + fine (simulated; 409 if already paid) |
| GET    | `/api/payments/my`            | My payment receipts / history            |
| GET    | `/api/notifications/my`       | My notifications                         |
| GET    | `/api/admin/summary`          | Admin analytics (admin role only)        |

## Plan

See [docs/PROJECT_PLAN.md](docs/PROJECT_PLAN.md) for requirements, innovative features, database design and the 14-day build plan.
