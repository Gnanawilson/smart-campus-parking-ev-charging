package com.campus.smartparking.repository;

import com.campus.smartparking.entity.ParkingZone;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ParkingZoneRepository extends JpaRepository<ParkingZone, Long> {
    List<ParkingZone> findAllByOrderByIdAsc();
}
