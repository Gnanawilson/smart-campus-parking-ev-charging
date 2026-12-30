package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingSlotRepository;
import com.campus.smartparking.repository.UserRepository;
import com.campus.smartparking.repository.VehicleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class BookingService {

    /** Peak pricing window: 9 AM to 11 AM. Solar (Green Points bonus): 11 AM to 3 PM. */
    static final int PEAK_START_HOUR = 9;
    static final int PEAK_END_HOUR = 11;
    static final int SOLAR_START_HOUR = 11;
    static final int SOLAR_END_HOUR = 15;
    static final BigDecimal FINE_PER_HOUR = new BigDecimal("50");

    private final BookingRepository bookings;
    private final ParkingSlotRepository slots;
    private final EvChargerRepository chargers;
    private final ChargingSessionRepository chargingSessions;
    private final UserRepository users;
    private final VehicleRepository vehicles;
    private final NotificationService notificationService;
    private final AvailabilityEventService availabilityEvents;
    private final WaitlistService waitlistService;

    public BookingService(BookingRepository bookings, ParkingSlotRepository slots,
                          EvChargerRepository chargers, ChargingSessionRepository chargingSessions,
                          UserRepository users, VehicleRepository vehicles,
                          NotificationService notificationService,
                          AvailabilityEventService availabilityEvents,
                          WaitlistService waitlistService) {
        this.bookings = bookings;
        this.slots = slots;
        this.chargers = chargers;
        this.chargingSessions = chargingSessions;
        this.users = users;
        this.vehicles = vehicles;
        this.notificationService = notificationService;
        this.availabilityEvents = availabilityEvents;
        this.waitlistService = waitlistService;
    }

    @Transactional
    public Booking create(AppUser user, Dtos.CreateBookingRequest request) {
        if (request.durationHours() < 1 || request.durationHours() > 24) {
            throw ApiException.badRequest("Duration must be between 1 and 24 hours");
        }
        ParkingSlot slot = null;
        EvCharger charger = null;

        if (request.type() == Enums.BookingType.PARKING || request.type() == Enums.BookingType.BUNDLE) {
            if (request.slotCode() == null || request.slotCode().isBlank()) {
                throw ApiException.badRequest("slotCode is required for parking bookings");
            }
            slot = slots.findByCodeIgnoreCase(request.slotCode().trim())
                    .orElseThrow(() -> ApiException.notFound("Slot " + request.slotCode() + " not found"));
            if (slot.getStatus() != Enums.SlotStatus.AVAILABLE) {
                throw ApiException.conflict("Slot " + slot.getCode() + " is " + slot.getStatus());
            }
            if (slot.getType() == Enums.SlotType.STAFF_RESERVED && user.getRole() == Enums.Role.STUDENT) {
                throw ApiException.badRequest("Slot " + slot.getCode() + " is reserved for staff");
            }
            // Accessible bays are reserved for permit holders. Enforced here
            // in the backend (not only hidden in the UI), so a direct API
            // booking cannot take one either.
            if (slot.getType() == Enums.SlotType.ACCESSIBLE && !user.isAccessiblePermit()) {
                throw ApiException.badRequest("Slot " + slot.getCode()
                        + " is an accessible bay, reserved for users who need it. "
                        + "If you need an accessible bay, switch on \"I need an accessible bay\" "
                        + "in your Profile first; otherwise please pick a standard slot.");
            }
            // A car cannot take a two-wheeler bay (and vice versa) when the
            // user has a saved vehicle; users without one are not blocked.
            var vehicle = vehicles.findByUserOrderByIdAsc(user).stream().findFirst().orElse(null);
            if (vehicle != null && vehicle.getCategory() != slot.getVehicleCategory()) {
                throw ApiException.badRequest("Slot " + slot.getCode() + " is a "
                        + (slot.getVehicleCategory() == Enums.VehicleCategory.TWO_WHEELER
                            ? "two-wheeler" : "four-wheeler")
                        + " bay and does not fit your saved vehicle. Pick a "
                        + (vehicle.getCategory() == Enums.VehicleCategory.TWO_WHEELER
                            ? "two-wheeler" : "four-wheeler") + " slot (green on the campus map).");
            }
        }
        if (request.type() == Enums.BookingType.EV || request.type() == Enums.BookingType.BUNDLE) {
            if (request.chargerCode() == null || request.chargerCode().isBlank()) {
                throw ApiException.badRequest("chargerCode is required for EV bookings");
            }
            charger = chargers.findByCodeIgnoreCase(request.chargerCode().trim())
                    .orElseThrow(() -> ApiException.notFound("Charger " + request.chargerCode() + " not found"));
            if (charger.getStatus() != Enums.ChargerStatus.AVAILABLE) {
                throw ApiException.conflict("Charger " + charger.getCode() + " is " + charger.getStatus());
            }
        }

        LocalDateTime start = request.startTime();
        LocalDateTime end = start.plusHours(request.durationHours());
        BigDecimal amount = BigDecimal.ZERO;
        if (slot != null) {
            boolean peak = start.getHour() >= PEAK_START_HOUR && start.getHour() < PEAK_END_HOUR;
            BigDecimal rate = peak ? slot.getZone().getPeakRate() : slot.getZone().getHourlyRate();
            amount = amount.add(rate.multiply(BigDecimal.valueOf(request.durationHours())));
            slot.setStatus(Enums.SlotStatus.BOOKED);
            slots.save(slot);
        }

        Booking booking = new Booking();
        booking.setBookingCode("BKG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        booking.setUser(user);
        booking.setSlot(slot);
        booking.setCharger(charger);
        booking.setType(request.type());
        booking.setStatus(Enums.BookingStatus.CONFIRMED);
        booking.setStartTime(start);
        booking.setEndTime(end);
        booking.setQrCode("CP-" + booking.getBookingCode()
                + (slot != null ? "-" + slot.getCode() : "")
                + (charger != null ? "-" + charger.getCode() : ""));

        if (charger != null) {
            // Estimate energy with the shared ChargingService model
            // (power x hours x 0.8 utilisation, capped at 40 kWh), so the
            // estimate, booking amount and final bill all agree.
            BigDecimal kwh = ChargingService.estimateKwh(charger.getPowerKw(), request.durationHours() * 60L);
            BigDecimal chargingCost = ChargingService.costFor(kwh, charger.getPricePerKwh());
            amount = amount.add(chargingCost);
            charger.setStatus(Enums.ChargerStatus.BOOKED);
            chargers.save(charger);

            booking.setAmount(amount);
            booking = bookings.save(booking);

            boolean solar = start.getHour() >= SOLAR_START_HOUR && start.getHour() < SOLAR_END_HOUR;
            int points = solar ? 60 : 25;
            ChargingSession session = new ChargingSession();
            session.setBooking(booking);
            session.setCharger(charger);
            session.setUser(user);
            session.setStatus(Enums.ChargingStatus.SCHEDULED);
            session.setEnergyKwh(kwh);
            session.setCost(chargingCost);
            session.setGreenPointsEarned(points);
            chargingSessions.save(session);

            user.setGreenPoints(user.getGreenPoints() + points);
            users.save(user);
        } else {
            booking.setAmount(amount);
            booking = bookings.save(booking);
        }

        // Booking the slot closes my own waitlist entry for it, if any.
        waitlistService.fulfilFor(user, slot);
        notificationService.notify(user, "Booking confirmed",
                booking.getBookingCode() + " is confirmed for " + start + ". Show the QR pass at the gate.",
                "BOOKING");
        availabilityEvents.publishAfterCommit("BOOKING_CREATED");
        return booking;
    }

    public List<Booking> myBookings(AppUser user) {
        return bookings.findByUserOrderByCreatedAtDesc(user);
    }

    @Transactional
    public Booking checkIn(AppUser user, Long bookingId) {
        Booking booking = ownedBooking(user, bookingId);
        if (booking.getStatus() != Enums.BookingStatus.CONFIRMED) {
            throw ApiException.badRequest("Only a confirmed booking can be checked in");
        }
        booking.setStatus(Enums.BookingStatus.ACTIVE);
        booking.setCheckedInAt(LocalDateTime.now());
        if (booking.getSlot() != null) {
            booking.getSlot().setStatus(Enums.SlotStatus.OCCUPIED);
            slots.save(booking.getSlot());
        }
        if (booking.getCharger() != null) {
            booking.getCharger().setStatus(Enums.ChargerStatus.CHARGING);
            chargers.save(booking.getCharger());
            // Check-in at the charger also starts the charging session.
            chargingSessions.findByBooking(booking).ifPresent(session -> {
                if (session.getStatus() == Enums.ChargingStatus.SCHEDULED) {
                    session.setStatus(Enums.ChargingStatus.CHARGING);
                    session.setStartedAt(booking.getCheckedInAt());
                    chargingSessions.save(session);
                }
            });
        }
        Booking saved = bookings.save(booking);
        availabilityEvents.publishAfterCommit("CHECKED_IN");
        return saved;
    }

    @Transactional
    public Booking checkOut(AppUser user, Long bookingId) {
        Booking booking = ownedBooking(user, bookingId);
        if (booking.getStatus() != Enums.BookingStatus.ACTIVE) {
            throw ApiException.badRequest("Only an active booking can be checked out");
        }
        LocalDateTime now = LocalDateTime.now();
        booking.setCheckedOutAt(now);
        booking.setStatus(Enums.BookingStatus.COMPLETED);
        if (now.isAfter(booking.getEndTime())) {
            long overstayHours = Math.max(1, Duration.between(booking.getEndTime(), now).toHours());
            booking.setFineAmount(FINE_PER_HOUR.multiply(BigDecimal.valueOf(overstayHours)));
            notificationService.notify(user, "Overstay fine",
                    "You overstayed " + booking.getBookingCode() + " by " + overstayHours
                            + " hour(s). Fine: Rs." + booking.getFineAmount(), "PAYMENT");
        }
        finishSession(booking, now);
        release(booking);
        Booking saved = bookings.save(booking);
        availabilityEvents.publishAfterCommit("CHECKED_OUT");
        return saved;
    }

    @Transactional
    public Booking cancel(AppUser user, Long bookingId) {
        Booking booking = ownedBooking(user, bookingId);
        if (booking.getStatus() == Enums.BookingStatus.COMPLETED
                || booking.getStatus() == Enums.BookingStatus.CANCELLED) {
            throw ApiException.badRequest("This booking can no longer be cancelled");
        }
        booking.setStatus(Enums.BookingStatus.CANCELLED);
        finishSession(booking, LocalDateTime.now());
        release(booking);
        notificationService.notify(user, "Booking cancelled",
                booking.getBookingCode() + " was cancelled and the slot was released.", "BOOKING");
        Booking saved = bookings.save(booking);
        availabilityEvents.publishAfterCommit("BOOKING_CANCELLED");
        return saved;
    }

    /** Bill actual energy (or cancel the estimate) when a booking ends. */
    private void finishSession(Booking booking, LocalDateTime now) {
        if (booking.getCharger() == null) return;
        chargingSessions.findByBooking(booking).ifPresent(session -> {
            ChargingService.finish(session, booking, now);
            chargingSessions.save(session);
        });
    }

    private void release(Booking booking) {
        if (booking.getSlot() != null && booking.getSlot().getStatus() != Enums.SlotStatus.MAINTENANCE) {
            booking.getSlot().setStatus(Enums.SlotStatus.AVAILABLE);
            slots.save(booking.getSlot());
            // First person on this slot's waitlist is notified first.
            waitlistService.offerNextWaiter(booking.getSlot());
        }
        if (booking.getCharger() != null && booking.getCharger().getStatus() != Enums.ChargerStatus.MAINTENANCE) {
            booking.getCharger().setStatus(Enums.ChargerStatus.AVAILABLE);
            chargers.save(booking.getCharger());
        }
    }

    private Booking ownedBooking(AppUser user, Long bookingId) {
        Booking booking = bookings.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Booking " + bookingId + " not found"));
        if (!booking.getUser().getId().equals(user.getId()) && user.getRole() != Enums.Role.ADMIN) {
            throw ApiException.unauthorized("This booking belongs to another user");
        }
        return booking;
    }
}
