# Smart Campus Parking and EV Charging Management System

Final year project by Wilson. Target completion: **3 January 2027**.

A smart system for campus parking and EV charging, used by **students, staff and admin**, each with a specific ID (`STU-…`, `STF-…`, `ADM-…`).

## Features

- Live parking availability by zone, with a real-time slot grid
- Parking slot booking with QR pass, check-in/check-out and overstay fines
- EV charger booking with charging sessions and cost calculation
- **Park + Charge bundle** — book parking and charging together, with a suggested charging window based on departure time
- Smart slot recommendation based on destination block and vehicle type
- No-show auto-release with waitlist, dynamic peak/off-peak pricing
- Payments, notifications, and an admin dashboard with analytics
- Green Points for off-peak/solar-hour charging, plus availability prediction

## Tech stack

React (Vite) Progressive Web App for web + mobile, Java Spring Boot REST API, MySQL, JWT authentication, real-time updates via WebSocket/SSE.

## Plan

See [docs/PROJECT_PLAN.md](docs/PROJECT_PLAN.md) for requirements, innovative features, database design and the 14-day build plan.
