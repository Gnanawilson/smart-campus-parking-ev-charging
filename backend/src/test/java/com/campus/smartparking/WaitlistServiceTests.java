package com.campus.smartparking;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.entity.WaitlistEntry;
import com.campus.smartparking.repository.ParkingSlotRepository;
import com.campus.smartparking.repository.VehicleRepository;
import com.campus.smartparking.repository.WaitlistEntryRepository;
import com.campus.smartparking.service.ApiException;
import com.campus.smartparking.service.NotificationService;
import com.campus.smartparking.service.WaitlistService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Slot waitlist: join a booked slot's queue, first waiter is offered the
 * slot when it frees, eligibility rules match booking rules.
 */
class WaitlistServiceTests {

    private final WaitlistEntryRepository entries = mock(WaitlistEntryRepository.class);
    private final ParkingSlotRepository slots = mock(ParkingSlotRepository.class);
    private final VehicleRepository vehicles = mock(VehicleRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final WaitlistService service =
            new WaitlistService(entries, slots, vehicles, notifications);

    private AppUser user(long id, boolean accessiblePermit) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setCampusId("STU-2026-00" + id);
        user.setRole(Enums.Role.STUDENT);
        user.setAccessiblePermit(accessiblePermit);
        return user;
    }

    private ParkingSlot slot(String code, Enums.SlotType type, Enums.SlotStatus status) {
        ParkingZone zone = new ParkingZone();
        zone.setId(1L);
        zone.setName("Block A");
        ParkingSlot slot = new ParkingSlot();
        slot.setId(10L);
        slot.setZone(zone);
        slot.setCode(code);
        slot.setType(type);
        slot.setVehicleCategory(Enums.VehicleCategory.FOUR_WHEELER);
        slot.setStatus(status);
        return slot;
    }

    @Test
    void joinBookedSlotQueuesUserAndNotifiesPosition() {
        AppUser user = user(1, false);
        ParkingSlot slot = slot("A-07", Enums.SlotType.STANDARD, Enums.SlotStatus.BOOKED);
        when(slots.findByCodeIgnoreCase("A-07")).thenReturn(Optional.of(slot));
        when(vehicles.findByUserOrderByIdAsc(user)).thenReturn(List.of());
        when(entries.save(any(WaitlistEntry.class))).thenAnswer(inv -> {
            WaitlistEntry e = inv.getArgument(0);
            e.setId(99L);
            return e;
        });
        when(entries.findBySlotAndStatusOrderByCreatedAtAscIdAsc(slot, Enums.WaitlistStatus.WAITING))
                .thenAnswer(inv -> List.of());

        WaitlistEntry entry = service.join(user, "A-07");

        assertEquals(Enums.WaitlistStatus.WAITING, entry.getStatus());
        verify(notifications).notify(eq(user), eq("Waitlist joined"), any(), eq("WAITLIST"));
    }

    @Test
    void joinFreeSlotIsRejectedBookItDirectly() {
        ParkingSlot slot = slot("A-08", Enums.SlotType.STANDARD, Enums.SlotStatus.AVAILABLE);
        when(slots.findByCodeIgnoreCase("A-08")).thenReturn(Optional.of(slot));
        ApiException ex = assertThrows(ApiException.class, () -> service.join(user(1, false), "A-08"));
        assertEquals(true, ex.getMessage().contains("book it directly"));
    }

    @Test
    void joinAccessibleBayWithoutPermitIsRejected() {
        ParkingSlot slot = slot("A-01", Enums.SlotType.ACCESSIBLE, Enums.SlotStatus.OCCUPIED);
        when(slots.findByCodeIgnoreCase("A-01")).thenReturn(Optional.of(slot));
        assertThrows(ApiException.class, () -> service.join(user(1, false), "A-01"));
    }

    @Test
    void duplicateWaitlistEntryIsRejected() {
        AppUser user = user(1, false);
        ParkingSlot slot = slot("A-07", Enums.SlotType.STANDARD, Enums.SlotStatus.BOOKED);
        when(slots.findByCodeIgnoreCase("A-07")).thenReturn(Optional.of(slot));
        when(vehicles.findByUserOrderByIdAsc(user)).thenReturn(List.of());
        when(entries.existsByUserAndSlotAndStatusIn(eq(user), eq(slot), any())).thenReturn(true);
        assertThrows(ApiException.class, () -> service.join(user, "A-07"));
    }

    @Test
    void freedSlotIsOfferedToFirstWaiterAndTheyAreNotified() {
        AppUser first = user(2, false);
        ParkingSlot slot = slot("A-07", Enums.SlotType.STANDARD, Enums.SlotStatus.AVAILABLE);
        WaitlistEntry entry = new WaitlistEntry();
        entry.setId(5L);
        entry.setUser(first);
        entry.setSlot(slot);
        entry.setStatus(Enums.WaitlistStatus.WAITING);
        when(entries.findFirstBySlotAndStatusOrderByCreatedAtAscIdAsc(slot, Enums.WaitlistStatus.WAITING))
                .thenReturn(Optional.of(entry));

        WaitlistEntry offered = service.offerNextWaiter(slot);

        assertNotNull(offered);
        assertEquals(Enums.WaitlistStatus.OFFERED, offered.getStatus());
        assertNotNull(offered.getOfferedAt());
        verify(notifications).notify(eq(first), eq("Waitlist: your slot is free"), any(), eq("WAITLIST"));
    }

    @Test
    void freedSlotWithEmptyQueueOffersNobody() {
        ParkingSlot slot = slot("A-09", Enums.SlotType.STANDARD, Enums.SlotStatus.AVAILABLE);
        when(entries.findFirstBySlotAndStatusOrderByCreatedAtAscIdAsc(slot, Enums.WaitlistStatus.WAITING))
                .thenReturn(Optional.empty());
        assertNull(service.offerNextWaiter(slot));
    }

    @Test
    void leaveMarksOwnEntryLeft() {
        AppUser user = user(1, false);
        WaitlistEntry entry = new WaitlistEntry();
        entry.setId(7L);
        entry.setUser(user);
        entry.setSlot(slot("A-07", Enums.SlotType.STANDARD, Enums.SlotStatus.BOOKED));
        entry.setStatus(Enums.WaitlistStatus.WAITING);
        when(entries.findById(7L)).thenReturn(Optional.of(entry));
        when(entries.save(any(WaitlistEntry.class))).thenAnswer(inv -> inv.getArgument(0));

        assertEquals(Enums.WaitlistStatus.LEFT, service.leave(user, 7L).getStatus());
    }
}
