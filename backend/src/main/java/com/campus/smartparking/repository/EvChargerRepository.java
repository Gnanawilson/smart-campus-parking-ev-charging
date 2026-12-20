package com.campus.smartparking.repository;

import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface EvChargerRepository extends JpaRepository<EvCharger, Long> {
    List<EvCharger> findAllByOrderByIdAsc();
    Optional<EvCharger> findByCodeIgnoreCase(String code);
    long countByStatus(Enums.ChargerStatus status);
}
