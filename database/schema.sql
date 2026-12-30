-- Smart Campus Parking and EV Charging Management System
-- MySQL 8 schema matching the Spring Boot JPA entities.
-- The backend can also create/update tables automatically (spring.jpa.hibernate.ddl-auto=update);
-- this file is the reference schema for the report and manual setup.

CREATE DATABASE IF NOT EXISTS campus_parking
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE campus_parking;

CREATE TABLE IF NOT EXISTS users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    campus_id     VARCHAR(30)  NOT NULL,
    full_name     VARCHAR(100) NOT NULL,
    email         VARCHAR(120) NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(20)  NOT NULL,             -- STUDENT / STAFF / ADMIN
    department    VARCHAR(100) NULL,
    phone         VARCHAR(20)  NULL,
    green_points  INT          NOT NULL DEFAULT 0,
    accessible_permit BOOLEAN  NOT NULL DEFAULT FALSE, -- may book ACCESSIBLE bays
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_campus_id (campus_id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS vehicles (
    id                  BIGINT      NOT NULL AUTO_INCREMENT,
    user_id             BIGINT      NOT NULL,
    registration_number VARCHAR(20) NOT NULL,
    fuel_type           VARCHAR(20) NOT NULL,        -- PETROL / DIESEL / EV / HYBRID
    category            VARCHAR(20) NOT NULL,        -- TWO_WHEELER / FOUR_WHEELER
    model               VARCHAR(60) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_vehicles_registration (registration_number),
    CONSTRAINT fk_vehicles_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS parking_zones (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    code        VARCHAR(30)   NOT NULL,
    name        VARCHAR(80)   NOT NULL,
    description VARCHAR(200)  NULL,
    distance    VARCHAR(30)   NULL,
    hourly_rate DECIMAL(8, 2) NOT NULL,
    peak_rate   DECIMAL(8, 2) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_zones_code (code)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS parking_slots (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    zone_id          BIGINT      NOT NULL,
    code             VARCHAR(20) NOT NULL,           -- e.g. A-07
    status           VARCHAR(20) NOT NULL,           -- AVAILABLE / BOOKED / OCCUPIED / MAINTENANCE
    type             VARCHAR(20) NOT NULL,           -- STANDARD / EV / ACCESSIBLE / STAFF_RESERVED
    vehicle_category VARCHAR(20) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_slots_code (code),
    KEY idx_slots_zone_status (zone_id, status),
    CONSTRAINT fk_slots_zone FOREIGN KEY (zone_id) REFERENCES parking_zones (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS ev_chargers (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    zone_id       BIGINT        NOT NULL,
    code          VARCHAR(20)   NOT NULL,            -- e.g. EV-A1
    connector     VARCHAR(30)   NOT NULL,            -- CCS2 / Type 2
    power_kw      INT           NOT NULL,
    status        VARCHAR(20)   NOT NULL,            -- AVAILABLE / BOOKED / CHARGING / MAINTENANCE
    price_per_kwh DECIMAL(8, 2) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chargers_code (code),
    CONSTRAINT fk_chargers_zone FOREIGN KEY (zone_id) REFERENCES parking_zones (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS bookings (
    id            BIGINT         NOT NULL AUTO_INCREMENT,
    booking_code  VARCHAR(30)    NOT NULL,
    user_id       BIGINT         NOT NULL,
    slot_id       BIGINT         NULL,
    charger_id    BIGINT         NULL,
    type          VARCHAR(20)    NOT NULL,           -- PARKING / EV / BUNDLE
    status        VARCHAR(20)    NOT NULL,           -- CONFIRMED / ACTIVE / COMPLETED / CANCELLED / NO_SHOW
    start_time    DATETIME(6)    NOT NULL,
    end_time      DATETIME(6)    NOT NULL,
    checked_in_at  DATETIME(6)   NULL,
    checked_out_at DATETIME(6)   NULL,
    amount        DECIMAL(10, 2) NOT NULL DEFAULT 0,
    fine_amount   DECIMAL(10, 2) NULL DEFAULT 0,
    qr_code       VARCHAR(60)    NULL,
    created_at    DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bookings_code (booking_code),
    KEY idx_bookings_user (user_id, created_at),
    CONSTRAINT fk_bookings_user    FOREIGN KEY (user_id)    REFERENCES users (id),
    CONSTRAINT fk_bookings_slot    FOREIGN KEY (slot_id)    REFERENCES parking_slots (id),
    CONSTRAINT fk_bookings_charger FOREIGN KEY (charger_id) REFERENCES ev_chargers (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS charging_sessions (
    id                  BIGINT         NOT NULL AUTO_INCREMENT,
    booking_id          BIGINT         NOT NULL,
    charger_id          BIGINT         NOT NULL,
    user_id             BIGINT         NOT NULL,
    status              VARCHAR(20)    NOT NULL,    -- SCHEDULED / CHARGING / COMPLETED / CANCELLED
    started_at          DATETIME(6)    NULL,
    ended_at            DATETIME(6)    NULL,
    energy_kwh          DECIMAL(8, 2)  NULL DEFAULT 0,
    cost                DECIMAL(10, 2) NULL DEFAULT 0,
    green_points_earned INT            NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_sessions_booking (booking_id),
    CONSTRAINT fk_sessions_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_sessions_charger FOREIGN KEY (charger_id) REFERENCES ev_chargers (id),
    CONSTRAINT fk_sessions_user    FOREIGN KEY (user_id)    REFERENCES users (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS payments (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    user_id        BIGINT         NOT NULL,
    booking_id     BIGINT         NOT NULL,
    amount         DECIMAL(10, 2) NOT NULL,
    method         VARCHAR(30)    NOT NULL,          -- WALLET / UPI / CARD / RAZORPAY_TEST
    status         VARCHAR(20)    NOT NULL,          -- PENDING / SUCCESS / FAILED / REFUNDED
    transaction_id VARCHAR(60)    NULL,
    paid_at        DATETIME(6)    NULL,
    created_at     DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payments_txn (transaction_id),
    CONSTRAINT fk_payments_user    FOREIGN KEY (user_id)    REFERENCES users (id),
    CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS notifications (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    user_id    BIGINT       NOT NULL,
    title      VARCHAR(120) NOT NULL,
    message    VARCHAR(500) NOT NULL,
    type       VARCHAR(30)  NOT NULL,                -- BOOKING / CHARGING / PAYMENT / REMINDER / SYSTEM
    is_read    BIT(1)       NOT NULL DEFAULT 0,
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_notifications_user (user_id, created_at),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS charger_fault_reports (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    charger_id      BIGINT       NOT NULL,
    reported_by_id  BIGINT       NOT NULL,
    fault_type      VARCHAR(30)  NOT NULL, -- NOT_CHARGING / CONNECTOR_DAMAGE / DISPLAY_ERROR / PAYMENT_ISSUE / OTHER
    description     VARCHAR(500) NOT NULL,
    status          VARCHAR(20)  NOT NULL, -- OPEN / RESOLVED
    created_at      DATETIME(6)  NOT NULL,
    resolved_at     DATETIME(6)  NULL,
    resolved_by_id  BIGINT       NULL,
    resolution_note VARCHAR(500) NULL,
    PRIMARY KEY (id),
    KEY idx_fault_charger_status (charger_id, status),
    CONSTRAINT fk_fault_charger     FOREIGN KEY (charger_id)     REFERENCES ev_chargers (id),
    CONSTRAINT fk_fault_reported_by FOREIGN KEY (reported_by_id) REFERENCES users (id),
    CONSTRAINT fk_fault_resolved_by FOREIGN KEY (resolved_by_id) REFERENCES users (id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS waitlist_entries (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    user_id    BIGINT      NOT NULL,
    slot_id    BIGINT      NOT NULL,
    status     VARCHAR(20) NOT NULL, -- WAITING / OFFERED / LEFT / FULFILLED
    created_at DATETIME(6) NOT NULL,
    offered_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_waitlist_slot_status (slot_id, status, created_at),
    KEY idx_waitlist_user (user_id, status),
    CONSTRAINT fk_waitlist_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_waitlist_slot FOREIGN KEY (slot_id) REFERENCES parking_slots (id)
) ENGINE = InnoDB;

-- ---------------------------------------------------------------------------
-- Seed data (the backend SeedDataLoader inserts the same demo data, including
-- BCrypt-hashed demo users, on first start when app.seed.enabled=true).
-- Demo logins, password "demo123": STU-2026-001, STF-2026-001, ADM-001
-- ---------------------------------------------------------------------------

INSERT INTO parking_zones (code, name, description, distance, hourly_rate, peak_rate) VALUES
    ('BLOCK_A', 'Block A', 'Main academic block · 2 min walk to CSE labs', '120 m', 20.00, 30.00),
    ('BLOCK_B', 'Block B', 'ECE / Mechanical block · near the canteen', '260 m', 20.00, 30.00),
    ('LIBRARY', 'Library', 'Central library and auditorium side', '340 m', 15.00, 25.00),
    ('HOSTEL', 'Hostel', 'Boys and girls hostel parking · overnight allowed', '520 m', 10.00, 15.00)
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- Example slots (the loader generates the full A/B/L/H grids).
INSERT INTO parking_slots (zone_id, code, status, type, vehicle_category)
SELECT id, 'A-01', 'OCCUPIED', 'STANDARD', 'FOUR_WHEELER' FROM parking_zones WHERE code = 'BLOCK_A'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO parking_slots (zone_id, code, status, type, vehicle_category)
SELECT id, 'A-02', 'AVAILABLE', 'STANDARD', 'FOUR_WHEELER' FROM parking_zones WHERE code = 'BLOCK_A'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO parking_slots (zone_id, code, status, type, vehicle_category)
SELECT id, 'A-06', 'AVAILABLE', 'EV', 'FOUR_WHEELER' FROM parking_zones WHERE code = 'BLOCK_A'
ON DUPLICATE KEY UPDATE status = VALUES(status);

INSERT INTO ev_chargers (zone_id, code, connector, power_kw, status, price_per_kwh)
SELECT id, 'EV-A1', 'CCS2', 60, 'AVAILABLE', 18.00 FROM parking_zones WHERE code = 'BLOCK_A'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO ev_chargers (zone_id, code, connector, power_kw, status, price_per_kwh)
SELECT id, 'EV-A2', 'Type 2', 22, 'CHARGING', 15.00 FROM parking_zones WHERE code = 'BLOCK_A'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO ev_chargers (zone_id, code, connector, power_kw, status, price_per_kwh)
SELECT id, 'EV-B1', 'CCS2', 60, 'AVAILABLE', 18.00 FROM parking_zones WHERE code = 'BLOCK_B'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO ev_chargers (zone_id, code, connector, power_kw, status, price_per_kwh)
SELECT id, 'EV-L1', 'Type 2', 22, 'BOOKED', 15.00 FROM parking_zones WHERE code = 'LIBRARY'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO ev_chargers (zone_id, code, connector, power_kw, status, price_per_kwh)
SELECT id, 'EV-H1', 'Type 2', 11, 'AVAILABLE', 12.00 FROM parking_zones WHERE code = 'HOSTEL'
ON DUPLICATE KEY UPDATE status = VALUES(status);
INSERT INTO ev_chargers (zone_id, code, connector, power_kw, status, price_per_kwh)
SELECT id, 'EV-H2', 'CCS2', 30, 'MAINTENANCE', 16.00 FROM parking_zones WHERE code = 'HOSTEL'
ON DUPLICATE KEY UPDATE status = VALUES(status);
