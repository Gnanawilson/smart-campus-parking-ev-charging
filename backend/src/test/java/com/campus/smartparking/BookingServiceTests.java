package com.campus.smartparking;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingSlotRepository;
import com.campus.smartparking.repository.UserRepository;
import com.campus.smartparking.repository.VehicleRepository;
import com.campus.smartparking.service.ApiException;
import com.campus.smartparking.service.AvailabilityEventService;
import com.campus.smartparking.service.BookingService;
import com.campus.smartparking.service.NotificationService;
import com.campus.smartparking.service.WaitlistService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Accessible-bay permit rule: enforced in BookingService itself, so a
 * direct API booking cannot take an accessible bay without a permit.
 */
class BookingServiceTests {

    private final BookingRepository bookings = mock(BookingRepository.class);
    private final ParkingSlotRepository slots = mock(ParkingSlotRepository.class);
    private final VehicleRepository vehicles = mock(VehicleRepository.class);

    private BookingService service(AppUser user, ParkingSlot slot) {
        when(slots.findByCodeIgnoreCase(slot.getCode())).thenReturn(Optional.of(slot));
        when(vehicles.findByUserOrderByIdAsc(user)).thenReturn(List.of());
        when(bookings.save(any(Booking.class))).thenAnswer(invocation -> invocation.getArgument(0));
        return new BookingService(bookings, slots, mock(EvChargerRepository.class),
                mock(ChargingSessionRepository.class), mock(UserRepository.class), vehicles,
                mock(NotificationService.class), mock(AvailabilityEventService.class),
                mock(WaitlistService.class));
    }

    private AppUser user(boolean accessiblePermit) {
        AppUser user = new AppUser();
        user.setId(1L);
        user.setCampusId("STU-2026-001");
        user.setRole(Enums.Role.STUDENT);
        user.setAccessiblePermit(accessiblePermit);
        return user;
    }

    private ParkingSlot slot(String code, Enums.SlotType type) {
        ParkingZone zone = new ParkingZone();
        zone.setId(1L);
        zone.setCode("BLOCK_A");
        zone.setName("Block A");
        zone.setHourlyRate(new BigDecimal("20"));
        zone.setPeakRate(new BigDecimal("30"));
        ParkingSlot slot = new ParkingSlot();
        slot.setZone(zone);
        slot.setCode(code);
        slot.setType(type);
        slot.setVehicleCategory(Enums.VehicleCategory.FOUR_WHEELER);
        slot.setStatus(Enums.SlotStatus.AVAILABLE);
        return slot;
    }

    private Dtos.CreateBookingRequest parking(String slotCode) {
        return new Dtos.CreateBookingRequest(Enums.BookingType.PARKING, slotCode, null,
                LocalDateTime.of(2026, 12, 30, 10, 0), 2);
    }

    @Test
    void userWithoutPermitCannotBookAccessibleBay() {
        AppUser student = user(false);
        ParkingSlot accessible = slot("A-09", Enums.SlotType.ACCESSIBLE);

        ApiException error = assertThrows(ApiException.class,
                () -> service(student, accessible).create(student, parking("A-09")));

        assertTrue(error.getMessage().contains("accessible bay"), error.getMessage());
        assertEquals(Enums.SlotStatus.AVAILABLE, accessible.getStatus());
        verify(bookings, never()).save(any());
    }

    @Test
    void permitHolderCanBookAccessibleBay() {
        AppUser student = user(true);
        ParkingSlot accessible = slot("A-09", Enums.SlotType.ACCESSIBLE);

        Booking booking = service(student, accessible).create(student, parking("A-09"));

        assertEquals(Enums.BookingStatus.CONFIRMED, booking.getStatus());
        assertEquals("A-09", booking.getSlot().getCode());
        assertEquals(Enums.SlotStatus.BOOKED, accessible.getStatus());
    }

    @Test
    void userWithoutPermitCanStillBookStandardSlot() {
        AppUser student = user(false);
        ParkingSlot standard = slot("A-02", Enums.SlotType.STANDARD);

        Booking booking = service(student, standard).create(student, parking("A-02"));

        assertEquals(Enums.BookingStatus.CONFIRMED, booking.getStatus());
        assertEquals(Enums.SlotStatus.BOOKED, standard.getStatus());
    }
}
