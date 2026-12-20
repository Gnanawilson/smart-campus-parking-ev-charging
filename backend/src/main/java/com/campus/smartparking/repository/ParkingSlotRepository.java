package com.campus.smartparking.repository;

import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ParkingSlotRepository extends JpaRepository<ParkingSlot, Long> {
    Optional<ParkingSlot> findByCodeIgnoreCase(String code);
    long countByStatus(Enums.SlotStatus status);
}
