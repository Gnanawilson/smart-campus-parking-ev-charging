# Smart Campus Parking and EV Charging Management System — Project Plan

Final year project by Wilson. Target completion: **3 January 2027** (2 weeks from 20 December 2026).
Repository: https://github.com/Gnanawilson/smart-campus-parking-ev-charging

## Users

| Role | ID format | Main abilities |
| --- | --- | --- |
| Student | `STU-2026-001` | Book parking slots and EV chargers, pay, receive notifications, view history |
| Staff | `STF-2026-001` | Same as student, plus reserved staff slots |
| Admin | `ADM-001` | Manage zones, slots, chargers, users, pricing; view analytics and reports |

Every user registers with their specific ID, role, and vehicle details (vehicle number, type: petrol/diesel/EV, two-wheeler/four-wheeler).

## Core features (must-have)

1. **Authentication with specific IDs** — role-based login (student / staff / admin), JWT-secured.
2. **Live availability** — parking zones (e.g. Block A, Block B, Library, Hostel) with a live slot grid: available / booked / occupied / maintenance. Updates in real time.
3. **Slot booking** — choose zone, slot, date and time window; get a booking with a QR pass.
4. **EV charger booking** — book a charger, start/stop a charging session, see estimated kWh and cost.
5. **Payments** — pay for parking and charging (test-mode payment gateway or simulated wallet), payment history and receipts.
6. **Notifications** — booking confirmed, reminder before slot time, charging complete, overstay warning, payment success.
7. **Admin dashboard** — occupancy by zone, revenue, peak hours, charger utilisation, user and slot management.

## Innovative features (what makes this project special)

1. **Park + Charge bundle** — book a parking slot and an EV charger together in one flow. The system estimates how much charge the vehicle needs by the user's departure time and suggests the best charging window.
2. **Smart slot recommendation** — suggests the best available slot based on the user's destination block, vehicle type, EV need and walking distance, instead of making the user search.
3. **No-show auto-release + waitlist** — if a user does not check in within 15 minutes, the slot is released automatically and offered to the first person on the waitlist, with a notification.
4. **Dynamic pricing** — peak-hour and off-peak rates for parking and charging, encouraging off-peak use and reducing congestion.
5. **QR check-in / check-out** — scan the booking QR at entry and exit; overstay beyond the booked time attracts an automatic fine.
6. **Green Points** — users earn points for EV charging during solar/off-peak hours and for releasing slots early; a leaderboard makes it fun and shows the campus carbon savings.
7. **Availability prediction** — simple prediction of how full each zone will be in the next hour, based on past booking patterns, so users can plan ahead.
8. **Charger fault reporting** — users report a faulty charger in one tap; admin sees it instantly and can mark it under maintenance.

## Tech stack (proposed)

- **Frontend (web + mobile):** React (Vite) as a responsive Progressive Web App (PWA) — one codebase that works as a website and installs on phones like a mobile app. This is the realistic way to cover web + mobile in 2 weeks; it can later be wrapped with Capacitor for app stores.
- **Backend:** Java with Spring Boot (REST APIs, Spring Security + JWT).
- **Database:** MySQL (or PostgreSQL).
- **Real-time updates:** WebSocket / Server-Sent Events for live slot availability.
- **Payments:** Razorpay test mode (or a simulated wallet if gateway setup is a problem).
- **Notifications:** In-app notifications first; email/push as an extension.

## Database tables (first draft)

`users`, `vehicles`, `parking_zones`, `parking_slots`, `ev_chargers`, `bookings`, `charging_sessions`, `payments`, `notifications`, `waitlist`, `green_points`

## 14-day plan

| Days | Dates | Work |
| --- | --- | --- |
| 1–2 | 21–22 Dec | Finalise requirements, database design, project setup (Spring Boot + React), user registration/login with IDs and roles |
| 3–4 | 23–24 Dec | Parking zones/slots, live availability grid, slot booking flow |
| 5–6 | 25–26 Dec | EV chargers, charger booking, charging sessions with cost calculation |
| 7–8 | 27–28 Dec | Payments, QR pass, check-in/check-out, overstay fines |
| 9–10 | 29–30 Dec | Notifications, waitlist + no-show auto-release, smart recommendation, dynamic pricing |
| 11–12 | 31 Dec–1 Jan | Admin dashboard with analytics, Green Points, availability prediction |
| 13 | 2 Jan | Testing, bug fixing, seed/demo data, screenshots |
| 14 | 3 Jan | Final polish, project report material, presentation/demo preparation |

## Future scope (for viva / report)

- ANPR (number-plate recognition) cameras at entry/exit
- IoT sensors in each slot for true real-time occupancy
- Native mobile apps and UPI payments
- Integration with campus solar panels for green charging schedules
- Multi-campus support
