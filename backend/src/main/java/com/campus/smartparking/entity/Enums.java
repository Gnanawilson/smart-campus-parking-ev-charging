package com.campus.smartparking.entity;

/** Shared enums for the domain model. */
public final class Enums {

    private Enums() {
    }

    public enum Role {
        STUDENT, STAFF, ADMIN;

        /** Role is encoded in the campus ID prefix: STU-, STF-, ADM-. */
        public static Role fromCampusId(String campusId) {
            String id = campusId == null ? "" : campusId.trim().toUpperCase();
            if (id.startsWith("STU-")) return STUDENT;
            if (id.startsWith("STF-")) return STAFF;
            if (id.startsWith("ADM-")) return ADMIN;
            throw new IllegalArgumentException("Campus ID must start with STU-, STF- or ADM-");
        }
    }

    public enum SlotStatus {AVAILABLE, BOOKED, OCCUPIED, MAINTENANCE}

    public enum SlotType {STANDARD, EV, ACCESSIBLE, STAFF_RESERVED}

    public enum ChargerStatus {AVAILABLE, BOOKED, CHARGING, MAINTENANCE}

    public enum BookingType {PARKING, EV, BUNDLE}

    public enum BookingStatus {CONFIRMED, ACTIVE, COMPLETED, CANCELLED, NO_SHOW}

    public enum ChargingStatus {SCHEDULED, CHARGING, COMPLETED, CANCELLED}

    public enum PaymentStatus {PENDING, SUCCESS, FAILED, REFUNDED}

    public enum FuelType {PETROL, DIESEL, EV, HYBRID}

    public enum VehicleCategory {TWO_WHEELER, FOUR_WHEELER}

    public enum FaultType {NOT_CHARGING, CONNECTOR_DAMAGE, DISPLAY_ERROR, PAYMENT_ISSUE, OTHER}

    public enum FaultStatus {OPEN, RESOLVED}

    public enum WaitlistStatus {WAITING, OFFERED, LEFT, FULFILLED}
}
