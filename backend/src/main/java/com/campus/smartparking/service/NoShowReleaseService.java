package com.campus.smartparking.service;

import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingSlotRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * No-show auto-release: a CONFIRMED booking that is not checked in within
 * 15 minutes becomes NO_SHOW and its slot/charger is freed for others,
 * with a notification to the user and a real-time availability event so
 * every open campus map recolours the slot green again.
 *
 * <p>The 15-minute window starts at the later of the booking start time
 * and the moment the booking was created, so a booking made for a start
 * time that has already passed still gets a fair 15 minutes to check in
 * instead of being released instantly.
 */
@Service
public class NoShowReleaseService {

    static final int GRACE_MINUTES = 15;

    private final BookingRepository bookings;
    private final ParkingSlotRepository slots;
    private final EvChargerRepository chargers;
    private final ChargingSessionRepository chargingSessions;
    private final NotificationService notificationService;
    private final AvailabilityEventService availabilityEvents;
    private final WaitlistService waitlistService;

    public NoShowReleaseService(BookingRepository bookings, ParkingSlotRepository slots,
                                EvChargerRepository chargers,
                                ChargingSessionRepository chargingSessions,
                                NotificationService notificationService,
                                AvailabilityEventService availabilityEvents,
                                WaitlistService waitlistService) {
        this.bookings = bookings;
        this.slots = slots;
        this.chargers = chargers;
        this.chargingSessions = chargingSessions;
        this.notificationService = notificationService;
        this.availabilityEvents = availabilityEvents;
        this.waitlistService = waitlistService;
    }

    /** Runs every minute; releases every booking past its check-in window. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    @Transactional
    public void releaseNoShows() {
        releaseNoShowsAt(LocalDateTime.now());
    }

    /** Visible for tests: release as if "now" were the given time. Returns count released. */
    @Transactional
    public int releaseNoShowsAt(LocalDateTime now) {
        List<Booking> confirmed = bookings.findByStatus(Enums.BookingStatus.CONFIRMED);
        int released = 0;
        for (Booking booking : confirmed) {
            LocalDateTime windowStart = booking.getStartTime().isAfter(booking.getCreatedAt())
                    ? booking.getStartTime() : booking.getCreatedAt();
            if (now.isBefore(windowStart.plusMinutes(GRACE_MINUTES))) {
                continue; // still inside the check-in window
            }
            booking.setStatus(Enums.BookingStatus.NO_SHOW);
            bookings.save(booking);
            if (booking.getSlot() != null
                    && booking.getSlot().getStatus() != Enums.SlotStatus.MAINTENANCE) {
                booking.getSlot().setStatus(Enums.SlotStatus.AVAILABLE);
                slots.save(booking.getSlot());
                // The freed slot is offered to the first waitlisted user.
                waitlistService.offerNextWaiter(booking.getSlot());
            }
            if (booking.getCharger() != null
                    && booking.getCharger().getStatus() != Enums.ChargerStatus.MAINTENANCE) {
                booking.getCharger().setStatus(Enums.ChargerStatus.AVAILABLE);
                chargers.save(booking.getCharger());
            }
            chargingSessions.findByBooking(booking).ifPresent(session -> {
                if (session.getStatus() == Enums.ChargingStatus.SCHEDULED) {
                    session.setStatus(Enums.ChargingStatus.CANCELLED);
                    chargingSessions.save(session);
                }
            });
            notificationService.notify(booking.getUser(), "Booking released (no-show)",
                    booking.getBookingCode() + " was not checked in within " + GRACE_MINUTES
                            + " minutes, so the slot was released for other users.", "BOOKING");
            released++;
        }
        if (released > 0) {
            availabilityEvents.publishAfterCommit("NO_SHOW_RELEASED");
        }
        return released;
    }
}
