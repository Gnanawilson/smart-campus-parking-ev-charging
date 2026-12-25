package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.math.BigDecimal;
import com.campus.smartparking.entity.Booking;
import java.util.List;
import java.util.Optional;

public interface ChargingSessionRepository extends JpaRepository<ChargingSession, Long> {
    List<ChargingSession> findByUserOrderByIdDesc(AppUser user);
    Optional<ChargingSession> findByBooking(Booking booking);
    long countByStatus(Enums.ChargingStatus status);

    @Query("select coalesce(sum(s.energyKwh), 0) from ChargingSession s where s.status = com.campus.smartparking.entity.Enums.ChargingStatus.COMPLETED")
    BigDecimal totalEnergyDelivered();
}
