package com.campus.smartparking;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingSlotRepository;
import com.campus.smartparking.service.AvailabilityEventService;
import com.campus.smartparking.service.NoShowReleaseService;
import com.campus.smartparking.service.NotificationService;
import com.campus.smartparking.service.WaitlistService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** No-show auto-release: 15-minute check-in window, then slot is freed. */
class NoShowReleaseServiceTests {

    private Booking booking(LocalDateTime start, LocalDateTime created) {
        AppUser user = new AppUser();
        user.setId(1L);
        user.setCampusId("STU-2026-001");
        ParkingSlot slot = new ParkingSlot();
        slot.setCode("A-07");
        slot.setStatus(Enums.SlotStatus.BOOKED);
        Booking booking = new Booking();
        booking.setBookingCode("BKG-TEST1");
        booking.setUser(user);
        booking.setSlot(slot);
        booking.setStatus(Enums.BookingStatus.CONFIRMED);
        booking.setStartTime(start);
        booking.setCreatedAt(created);
        return booking;
    }

    private NoShowReleaseService service(Booking booking, NotificationService notifications,
                                         AvailabilityEventService events) {
        BookingRepository bookings = mock(BookingRepository.class);
        when(bookings.findByStatus(Enums.BookingStatus.CONFIRMED)).thenReturn(List.of(booking));
        ChargingSessionRepository sessions = mock(ChargingSessionRepository.class);
        when(sessions.findByBooking(booking)).thenReturn(Optional.empty());
        return new NoShowReleaseService(bookings, mock(ParkingSlotRepository.class),
                mock(EvChargerRepository.class), sessions, notifications, events,
                mock(WaitlistService.class));
    }

    @Test
    void bookingNotCheckedInWithin15MinutesIsReleasedAndUserNotified() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 28, 9, 0);
        Booking booking = booking(start, start.minusDays(1));
        NotificationService notifications = mock(NotificationService.class);
        AvailabilityEventService events = mock(AvailabilityEventService.class);

        int released = service(booking, notifications, events).releaseNoShowsAt(start.plusMinutes(16));

        assertEquals(1, released);
        assertEquals(Enums.BookingStatus.NO_SHOW, booking.getStatus());
        assertEquals(Enums.SlotStatus.AVAILABLE, booking.getSlot().getStatus());
        verify(notifications).notify(eq(booking.getUser()), eq("Booking released (no-show)"), any(), eq("BOOKING"));
        verify(events).publishAfterCommit("NO_SHOW_RELEASED");
    }

    @Test
    void bookingInsideCheckInWindowIsKept() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 28, 9, 0);
        Booking booking = booking(start, start.minusDays(1));
        NotificationService notifications = mock(NotificationService.class);
        AvailabilityEventService events = mock(AvailabilityEventService.class);

        int released = service(booking, notifications, events).releaseNoShowsAt(start.plusMinutes(10));

        assertEquals(0, released);
        assertEquals(Enums.BookingStatus.CONFIRMED, booking.getStatus());
        assertEquals(Enums.SlotStatus.BOOKED, booking.getSlot().getStatus());
        verify(notifications, never()).notify(any(), any(), any(), any());
    }

    @Test
    void bookingMadeAfterStartTimeStillGets15MinutesFromCreation() {
        // Booked at 4 PM for a 9 AM start (already passed): window runs from
        // creation, so it is NOT released instantly at 4:05 PM.
        LocalDateTime created = LocalDateTime.of(2026, 12, 28, 16, 0);
        Booking booking = booking(LocalDateTime.of(2026, 12, 28, 9, 0), created);
        int released = service(booking, mock(NotificationService.class),
                mock(AvailabilityEventService.class)).releaseNoShowsAt(created.plusMinutes(5));
        assertEquals(0, released);
        assertEquals(Enums.BookingStatus.CONFIRMED, booking.getStatus());
    }
}
