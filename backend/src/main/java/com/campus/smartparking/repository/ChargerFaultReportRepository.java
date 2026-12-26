package com.campus.smartparking.repository;
import com.campus.smartparking.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ChargerFaultReportRepository extends JpaRepository<ChargerFaultReport, Long> {
    List<ChargerFaultReport> findAllByOrderByCreatedAtDesc();
    List<ChargerFaultReport> findByReportedByOrderByCreatedAtDesc(AppUser user);
    boolean existsByChargerAndReportedByAndStatus(EvCharger charger, AppUser user, Enums.FaultStatus status);
    long countByChargerAndStatus(EvCharger charger, Enums.FaultStatus status);
}
