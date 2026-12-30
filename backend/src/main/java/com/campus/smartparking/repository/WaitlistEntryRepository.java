package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.WaitlistEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, Long> {
    /** My active entries (WAITING / OFFERED), newest first. */
    List<WaitlistEntry> findByUserAndStatusInOrderByCreatedAtDesc(
            AppUser user, Collection<Enums.WaitlistStatus> statuses);

    /** The queue for one slot in join order — index 0 is next to be offered. */
    List<WaitlistEntry> findBySlotAndStatusOrderByCreatedAtAscIdAsc(
            ParkingSlot slot, Enums.WaitlistStatus status);

    Optional<WaitlistEntry> findFirstBySlotAndStatusOrderByCreatedAtAscIdAsc(
            ParkingSlot slot, Enums.WaitlistStatus status);

    boolean existsByUserAndSlotAndStatusIn(
            AppUser user, ParkingSlot slot, Collection<Enums.WaitlistStatus> statuses);

    List<WaitlistEntry> findByUserAndSlotAndStatusIn(
            AppUser user, ParkingSlot slot, Collection<Enums.WaitlistStatus> statuses);
}
