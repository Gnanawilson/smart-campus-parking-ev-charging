package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingSlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * EV charging sessions: estimate before booking, start/stop while charging,
 * and the final kWh + cost when the session ends.
 *
 * <p>Energy model (same everywhere, so the estimate, the booking amount and
 * the final bill agree): {@code kWh = charger power (kW) x hours x 0.8}
 * utilisation, capped at 40 kWh per session. Cost is {@code kWh x price/kWh}.
 * When a session stops early the booking amount is adjusted from the
 * estimate to the energy actually delivered, so the user only pays for
 * what they used.
 */
@Service
public class ChargingService {

    static final BigDecimal UTILISATION = new BigDecimal("0.8");
    static final BigDecimal MAX_KWH = new BigDecimal("40");

    private final BookingRepository bookings;
    private final ChargingSessionRepository sessions;
    private final EvChargerRepository chargers;
    private final ParkingSlotRepository slots;
    private final NotificationService notificationService;
    private final AvailabilityEventService availabilityEvents;

    public ChargingService(BookingRepository bookings, ChargingSessionRepository sessions,
                           EvChargerRepository chargers, ParkingSlotRepository slots,
                           NotificationService notificationService,
                           AvailabilityEventService availabilityEvents) {
        this.bookings = bookings;
        this.sessions = sessions;
        this.chargers = chargers;
        this.slots = slots;
        this.notificationService = notificationService;
        this.availabilityEvents = availabilityEvents;
    }

    /** Estimated energy for charging {@code minutes} on a {@code powerKw} charger. */
    public static BigDecimal estimateKwh(int powerKw, long minutes) {
        return BigDecimal.valueOf(powerKw)
                .multiply(BigDecimal.valueOf(Math.max(0, minutes)))
                .divide(BigDecimal.valueOf(60), 4, RoundingMode.HALF_UP)
                .multiply(UTILISATION)
                .min(MAX_KWH)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** Cost of {@code kwh} at {@code pricePerKwh}, rounded to paise. */
    public static BigDecimal costFor(BigDecimal kwh, BigDecimal pricePerKwh) {
        return kwh.multiply(pricePerKwh).setScale(2, RoundingMode.HALF_UP);
    }

    /** Estimate for one charger, shown before the user confirms a booking. */
    public Dtos.ChargingEstimateResponse estimate(String chargerCode, int minutes) {
        if (minutes < 1 || minutes > 24 * 60) {
            throw ApiException.badRequest("Charging time must be between 1 minute and 24 hours");
        }
        EvCharger charger = chargers.findByCodeIgnoreCase(chargerCode == null ? "" : chargerCode.trim())
                .orElseThrow(() -> ApiException.notFound("Charger " + chargerCode + " not found"));
        BigDecimal kwh = estimateKwh(charger.getPowerKw(), minutes);
        return new Dtos.ChargingEstimateResponse(charger.getCode(), charger.getPowerKw(), minutes,
                kwh, charger.getPricePerKwh(), costFor(kwh, charger.getPricePerKwh()));
    }

    public List<ChargingSession> mySessions(AppUser user) {
        return sessions.findByUserOrderByIdDesc(user);
    }

    /**
     * Start charging for an EV or Park + Charge booking. Starting also
     * checks the booking in (slot occupied for a bundle), so the user has
     * one tap at the charger instead of check-in plus start.
     */
    @Transactional
    public ChargingSession start(AppUser user, Long bookingId) {
        Booking booking = ownedBooking(user, bookingId);
        ChargingSession session = sessionFor(booking);
        if (session.getStatus() != Enums.ChargingStatus.SCHEDULED) {
            throw ApiException.badRequest("This charging session is already " + session.getStatus());
        }
        if (booking.getStatus() != Enums.BookingStatus.CONFIRMED
                && booking.getStatus() != Enums.BookingStatus.ACTIVE) {
            throw ApiException.badRequest("Only a confirmed booking can start charging");
        }
        LocalDateTime now = LocalDateTime.now();
        session.setStatus(Enums.ChargingStatus.CHARGING);
        session.setStartedAt(now);
        sessions.save(session);

        EvCharger charger = booking.getCharger();
        charger.setStatus(Enums.ChargerStatus.CHARGING);
        chargers.save(charger);

        if (booking.getStatus() == Enums.BookingStatus.CONFIRMED) {
            booking.setStatus(Enums.BookingStatus.ACTIVE);
            booking.setCheckedInAt(now);
            if (booking.getSlot() != null) {
                booking.getSlot().setStatus(Enums.SlotStatus.OCCUPIED);
                slots.save(booking.getSlot());
            }
            bookings.save(booking);
        }
        notificationService.notify(user, "Charging started",
                charger.getCode() + " is charging. Estimated " + session.getEnergyKwh()
                        + " kWh for Rs." + session.getCost() + ". Stop the session when you are done.",
                "CHARGING");
        availabilityEvents.publishAfterCommit("CHARGING_STARTED");
        return session;
    }

    /**
     * Stop charging: bill the energy actually delivered (minimum one
     * minute), free the charger for the next user, and adjust the booking
     * amount from the estimate to the real cost. A Park + Charge bundle
     * keeps its parking slot until check-out; an EV-only booking completes.
     */
    @Transactional
    public ChargingSession stop(AppUser user, Long bookingId) {
        Booking booking = ownedBooking(user, bookingId);
        ChargingSession session = sessionFor(booking);
        if (session.getStatus() != Enums.ChargingStatus.CHARGING) {
            throw ApiException.badRequest("This charging session is not charging");
        }
        LocalDateTime now = LocalDateTime.now();
        finish(session, booking, now);

        EvCharger charger = booking.getCharger();
        if (charger.getStatus() != Enums.ChargerStatus.MAINTENANCE) {
            charger.setStatus(Enums.ChargerStatus.AVAILABLE);
            chargers.save(charger);
        }
        if (booking.getType() == Enums.BookingType.EV) {
            booking.setStatus(Enums.BookingStatus.COMPLETED);
            booking.setCheckedOutAt(now);
        }
        bookings.save(booking);
        notificationService.notify(user, "Charging complete",
                charger.getCode() + " delivered " + session.getEnergyKwh() + " kWh for Rs."
                        + session.getCost() + ". Please move your vehicle so the next user can charge.",
                "CHARGING");
        availabilityEvents.publishAfterCommit("CHARGING_STOPPED");
        return session;
    }

    /**
     * Close a session at check-out/cancel time from BookingService, using
     * the same actual-energy billing as {@link #stop}. A session that never
     * started is cancelled and its estimated cost is removed from the bill.
     */
    public static void finish(ChargingSession session, Booking booking, LocalDateTime now) {
        BigDecimal estimatedCost = session.getCost();
        if (session.getStatus() == Enums.ChargingStatus.CHARGING && session.getStartedAt() != null) {
            long minutes = Math.max(1, Duration.between(session.getStartedAt(), now).toMinutes());
            BigDecimal kwh = estimateKwh(session.getCharger().getPowerKw(), minutes);
            session.setEnergyKwh(kwh);
            session.setCost(costFor(kwh, session.getCharger().getPricePerKwh()));
            session.setStatus(Enums.ChargingStatus.COMPLETED);
        } else if (session.getStatus() == Enums.ChargingStatus.SCHEDULED) {
            session.setEnergyKwh(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            session.setCost(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            session.setStatus(Enums.ChargingStatus.CANCELLED);
        } else {
            return; // already finished: never bill twice
        }
        session.setEndedAt(now);
        BigDecimal adjusted = booking.getAmount().subtract(estimatedCost).add(session.getCost());
        booking.setAmount(adjusted.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
    }

    private ChargingSession sessionFor(Booking booking) {
        if (booking.getCharger() == null) {
            throw ApiException.badRequest("This booking has no EV charger");
        }
        return sessions.findByBooking(booking)
                .orElseThrow(() -> ApiException.notFound("No charging session for " + booking.getBookingCode()));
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
