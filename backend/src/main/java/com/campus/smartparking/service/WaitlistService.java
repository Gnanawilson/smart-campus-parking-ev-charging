package com.campus.smartparking.service;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.WaitlistEntry;
import com.campus.smartparking.repository.ParkingSlotRepository;
import com.campus.smartparking.repository.VehicleRepository;
import com.campus.smartparking.repository.WaitlistEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Slot waitlist: when a wanted slot is BOOKED or OCCUPIED, a user joins
 * its queue instead of repeatedly refreshing the map. The moment the slot
 * is freed — booking cancelled, check-out, or no-show auto-release — the
 * first person in the queue is marked OFFERED and notified first.
 *
 * <p>The same eligibility rules as booking apply here (staff-reserved,
 * accessible-permit and vehicle-size), so nobody can waitlist a bay they
 * would not be allowed to book. A free slot needs no waitlist: the user
 * is told to book it directly. Maintenance slots cannot be waitlisted
 * because nothing in the system frees them automatically.
 */
@Service
public class WaitlistService {

    static final List<Enums.WaitlistStatus> ACTIVE =
            List.of(Enums.WaitlistStatus.WAITING, Enums.WaitlistStatus.OFFERED);

    private final WaitlistEntryRepository entries;
    private final ParkingSlotRepository slots;
    private final VehicleRepository vehicles;
    private final NotificationService notificationService;

    public WaitlistService(WaitlistEntryRepository entries, ParkingSlotRepository slots,
                           VehicleRepository vehicles, NotificationService notificationService) {
        this.entries = entries;
        this.slots = slots;
        this.vehicles = vehicles;
        this.notificationService = notificationService;
    }

    @Transactional
    public WaitlistEntry join(AppUser user, String slotCode) {
        ParkingSlot slot = slots.findByCodeIgnoreCase(slotCode == null ? "" : slotCode.trim())
                .orElseThrow(() -> ApiException.notFound("Slot " + slotCode + " not found"));
        if (slot.getStatus() == Enums.SlotStatus.AVAILABLE) {
            throw ApiException.badRequest("Slot " + slot.getCode()
                    + " is free right now — book it directly, no waitlist needed.");
        }
        if (slot.getStatus() == Enums.SlotStatus.MAINTENANCE) {
            throw ApiException.badRequest("Slot " + slot.getCode()
                    + " is under maintenance and cannot be waitlisted. Pick another slot.");
        }
        if (slot.getType() == Enums.SlotType.STAFF_RESERVED && user.getRole() == Enums.Role.STUDENT) {
            throw ApiException.badRequest("Slot " + slot.getCode() + " is reserved for staff");
        }
        if (slot.getType() == Enums.SlotType.ACCESSIBLE && !user.isAccessiblePermit()) {
            throw ApiException.badRequest("Slot " + slot.getCode()
                    + " is an accessible bay, reserved for users who need it. "
                    + "If you need an accessible bay, switch on \"I need an accessible bay\" "
                    + "in your Profile first; otherwise please pick a standard slot.");
        }
        var vehicle = vehicles.findByUserOrderByIdAsc(user).stream().findFirst().orElse(null);
        if (vehicle != null && vehicle.getCategory() != slot.getVehicleCategory()) {
            throw ApiException.badRequest("Slot " + slot.getCode() + " does not fit your saved vehicle. "
                    + "Pick a " + (vehicle.getCategory() == Enums.VehicleCategory.TWO_WHEELER
                        ? "two-wheeler" : "four-wheeler") + " slot to waitlist.");
        }
        if (entries.existsByUserAndSlotAndStatusIn(user, slot, ACTIVE)) {
            throw ApiException.conflict("You are already on the waitlist for slot " + slot.getCode());
        }
        WaitlistEntry entry = new WaitlistEntry();
        entry.setUser(user);
        entry.setSlot(slot);
        entry.setStatus(Enums.WaitlistStatus.WAITING);
        entry = entries.save(entry);
        notificationService.notify(user, "Waitlist joined",
                "You are number " + positionOf(entry) + " in the queue for slot " + slot.getCode()
                        + " (" + slot.getZone().getName() + "). We will notify you first when it frees up.",
                "WAITLIST");
        return entry;
    }

    /** My active (WAITING / OFFERED) entries, newest first. */
    public List<WaitlistEntry> myEntries(AppUser user) {
        return entries.findByUserAndStatusInOrderByCreatedAtDesc(user, ACTIVE);
    }

    @Transactional
    public WaitlistEntry leave(AppUser user, Long entryId) {
        WaitlistEntry entry = entries.findById(entryId)
                .orElseThrow(() -> ApiException.notFound("Waitlist entry " + entryId + " not found"));
        if (!entry.getUser().getId().equals(user.getId()) && user.getRole() != Enums.Role.ADMIN) {
            throw ApiException.unauthorized("This waitlist entry belongs to another user");
        }
        if (!ACTIVE.contains(entry.getStatus())) {
            throw ApiException.badRequest("This waitlist entry is no longer active");
        }
        entry.setStatus(Enums.WaitlistStatus.LEFT);
        return entries.save(entry);
    }

    /**
     * Called whenever a slot becomes AVAILABLE. Offers it to the first
     * person in the queue (FIFO) and notifies them; returns that entry,
     * or null when nobody is waiting.
     */
    @Transactional
    public WaitlistEntry offerNextWaiter(ParkingSlot slot) {
        if (slot == null) return null;
        return entries.findFirstBySlotAndStatusOrderByCreatedAtAscIdAsc(
                        slot, Enums.WaitlistStatus.WAITING)
                .map(entry -> {
                    entry.setStatus(Enums.WaitlistStatus.OFFERED);
                    entry.setOfferedAt(LocalDateTime.now());
                    entries.save(entry);
                    notificationService.notify(entry.getUser(), "Waitlist: your slot is free",
                            "Slot " + slot.getCode() + " (" + slot.getZone().getName()
                                    + ") just became free and you were first on its waitlist. "
                                    + "Book it now from the campus map before someone else takes it.",
                            "WAITLIST");
                    return entry;
                })
                .orElse(null);
    }

    /** Booking the slot closes my own active waitlist entry for it. */
    @Transactional
    public void fulfilFor(AppUser user, ParkingSlot slot) {
        if (slot == null) return;
        for (WaitlistEntry entry : entries.findByUserAndSlotAndStatusIn(user, slot, ACTIVE)) {
            entry.setStatus(Enums.WaitlistStatus.FULFILLED);
            entries.save(entry);
        }
    }

    /** 1-based queue position while WAITING; 0 once OFFERED (your turn). */
    public int positionOf(WaitlistEntry entry) {
        if (entry.getStatus() != Enums.WaitlistStatus.WAITING) return 0;
        List<WaitlistEntry> queue = entries.findBySlotAndStatusOrderByCreatedAtAscIdAsc(
                entry.getSlot(), Enums.WaitlistStatus.WAITING);
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).getId() != null && queue.get(i).getId().equals(entry.getId())) {
                return i + 1;
            }
        }
        return queue.size() + 1;
    }
}
