package com.campus.smartparking.service;
import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.*;
import com.campus.smartparking.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Charger fault reporting: any logged-in user reports a fault, an
 * available charger immediately goes to MAINTENANCE so nobody books a
 * broken charger, admins are notified, and resolving the last open
 * report returns the charger to AVAILABLE.
 */
@Service
public class ChargerFaultService {
    private final ChargerFaultReportRepository reports;
    private final EvChargerRepository chargers;
    private final UserRepository users;
    private final NotificationService notifications;
    private final AvailabilityEventService availabilityEvents;

    public ChargerFaultService(ChargerFaultReportRepository reports, EvChargerRepository chargers,
                               UserRepository users, NotificationService notifications,
                               AvailabilityEventService availabilityEvents) {
        this.reports = reports; this.chargers = chargers; this.users = users;
        this.notifications = notifications; this.availabilityEvents = availabilityEvents;
    }

    @Transactional
    public ChargerFaultReport report(AppUser user, String chargerCode, Dtos.CreateFaultReportRequest request) {
        EvCharger charger = chargers.findByCodeIgnoreCase(chargerCode == null ? "" : chargerCode.trim())
                .orElseThrow(() -> ApiException.notFound("Charger " + chargerCode + " not found"));
        if (reports.existsByChargerAndReportedByAndStatus(charger, user, Enums.FaultStatus.OPEN)) {
            throw ApiException.conflict("You already have an open fault report for " + charger.getCode());
        }
        ChargerFaultReport report = new ChargerFaultReport();
        report.setCharger(charger); report.setReportedBy(user);
        report.setFaultType(request.faultType()); report.setDescription(request.description().trim());
        reports.save(report);
        // Only an idle charger is pulled out of service immediately; a
        // booked/charging one keeps its session and admin decides next.
        if (charger.getStatus() == Enums.ChargerStatus.AVAILABLE) {
            charger.setStatus(Enums.ChargerStatus.MAINTENANCE); chargers.save(charger);
        }
        for (AppUser admin : users.findByRole(Enums.Role.ADMIN)) {
            notifications.notify(admin, "Charger fault reported",
                charger.getCode() + " (" + charger.getZone().getName() + "): " + request.faultType()
                + " reported by " + user.getCampusId() + ". " + report.getDescription(), "FAULT");
        }
        notifications.notify(user, "Fault report received",
            "Thanks, your " + charger.getCode() + " fault report is with the admin team. "
            + "You will be notified when it is resolved.", "FAULT");
        availabilityEvents.publishAfterCommit("CHARGER_FAULT_REPORTED");
        return report;
    }

    public List<ChargerFaultReport> myReports(AppUser user) {
        return reports.findByReportedByOrderByCreatedAtDesc(user);
    }

    public List<ChargerFaultReport> allReports() {
        return reports.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public ChargerFaultReport resolve(AppUser admin, Long reportId, Dtos.ResolveFaultReportRequest request) {
        ChargerFaultReport report = reports.findById(reportId)
                .orElseThrow(() -> ApiException.notFound("Fault report " + reportId + " not found"));
        if (report.getStatus() == Enums.FaultStatus.RESOLVED) {
            throw ApiException.badRequest("This fault report is already resolved");
        }
        report.setStatus(Enums.FaultStatus.RESOLVED);
        report.setResolvedAt(LocalDateTime.now()); report.setResolvedBy(admin);
        report.setResolutionNote(request != null && request.note() != null && !request.note().isBlank()
                ? request.note().trim() : "Maintenance completed");
        reports.save(report);
        EvCharger charger = report.getCharger();
        if (charger.getStatus() == Enums.ChargerStatus.MAINTENANCE
                && reports.countByChargerAndStatus(charger, Enums.FaultStatus.OPEN) == 0) {
            charger.setStatus(Enums.ChargerStatus.AVAILABLE); chargers.save(charger);
        }
        notifications.notify(report.getReportedBy(), "Charger fault resolved",
            charger.getCode() + " is fixed: " + report.getResolutionNote()
            + ". Charger status is now " + charger.getStatus() + ".", "FAULT");
        availabilityEvents.publishAfterCommit("CHARGER_FAULT_RESOLVED");
        return report;
    }
}
