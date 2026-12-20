package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.math.BigDecimal;
import java.util.List;

public interface ChargingSessionRepository extends JpaRepository<ChargingSession, Long> {
    List<ChargingSession> findByUserOrderByIdDesc(AppUser user);
    long countByStatus(Enums.ChargingStatus status);

    @Query("select coalesce(sum(s.energyKwh), 0) from ChargingSession s where s.status = com.campus.smartparking.entity.Enums.ChargingStatus.COMPLETED")
    BigDecimal totalEnergyDelivered();
}
