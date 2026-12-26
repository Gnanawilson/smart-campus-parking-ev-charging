package com.campus.smartparking;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.ChargerFaultReport;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.repository.ChargerFaultReportRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.UserRepository;
import com.campus.smartparking.service.ApiException;
import com.campus.smartparking.service.AvailabilityEventService;
import com.campus.smartparking.service.ChargerFaultService;
import com.campus.smartparking.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Charger fault reporting: report -> MAINTENANCE, resolve -> AVAILABLE. */
class ChargerFaultServiceTests {

    private ChargerFaultReportRepository reports;
    private EvChargerRepository chargers;
    private UserRepository users;
    private NotificationService notifications;
    private ChargerFaultService service;
    private EvCharger charger;
    private AppUser student;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        reports = mock(ChargerFaultReportRepository.class);
        chargers = mock(EvChargerRepository.class);
        users = mock(UserRepository.class);
        notifications = mock(NotificationService.class);
        service = new ChargerFaultService(reports, chargers, users, notifications,
                mock(AvailabilityEventService.class));

        ParkingZone zone = new ParkingZone();
        zone.setName("Block A");
        charger = new EvCharger();
        charger.setCode("EV-A1");
        charger.setZone(zone);
        charger.setStatus(Enums.ChargerStatus.AVAILABLE);

        student = new AppUser();
        student.setId(1L);
        student.setCampusId("STU-2026-001");
        student.setRole(Enums.Role.STUDENT);
        admin = new AppUser();
        admin.setId(2L);
        admin.setCampusId("ADM-001");
        admin.setRole(Enums.Role.ADMIN);

        when(chargers.findByCodeIgnoreCase("EV-A1")).thenReturn(Optional.of(charger));
        when(users.findByRole(Enums.Role.ADMIN)).thenReturn(List.of(admin));
    }

    @Test
    void reportingFaultOnIdleChargerMarksMaintenanceAndNotifiesAdmin() {
        ChargerFaultReport report = service.report(student, "EV-A1",
                new Dtos.CreateFaultReportRequest(Enums.FaultType.NOT_CHARGING, "Plug in, no power"));

        assertEquals(Enums.FaultStatus.OPEN, report.getStatus());
        assertEquals(Enums.ChargerStatus.MAINTENANCE, charger.getStatus());
        verify(notifications).notify(eq(admin), eq("Charger fault reported"), any(), eq("FAULT"));
        verify(notifications).notify(eq(student), eq("Fault report received"), any(), eq("FAULT"));
    }

    @Test
    void duplicateOpenReportFromSameUserIsRejected() {
        when(reports.existsByChargerAndReportedByAndStatus(charger, student, Enums.FaultStatus.OPEN))
                .thenReturn(true);
        assertThrows(ApiException.class, () -> service.report(student, "EV-A1",
                new Dtos.CreateFaultReportRequest(Enums.FaultType.OTHER, "Again")));
    }

    @Test
    void resolvingLastOpenReportReturnsChargerToAvailable() {
        ChargerFaultReport report = new ChargerFaultReport();
        report.setId(7L);
        report.setCharger(charger);
        report.setReportedBy(student);
        report.setFaultType(Enums.FaultType.CONNECTOR_DAMAGE);
        report.setDescription("Cable cut");
        charger.setStatus(Enums.ChargerStatus.MAINTENANCE);
        when(reports.findById(7L)).thenReturn(Optional.of(report));
        when(reports.countByChargerAndStatus(charger, Enums.FaultStatus.OPEN)).thenReturn(0L);

        ChargerFaultReport resolved = service.resolve(admin, 7L,
                new Dtos.ResolveFaultReportRequest("Cable replaced"));

        assertEquals(Enums.FaultStatus.RESOLVED, resolved.getStatus());
        assertEquals(Enums.ChargerStatus.AVAILABLE, charger.getStatus());
        verify(notifications).notify(eq(student), eq("Charger fault resolved"), any(), eq("FAULT"));
    }

    @Test
    void resolvingTwiceIsRejected() {
        ChargerFaultReport report = new ChargerFaultReport();
        report.setId(8L);
        report.setCharger(charger);
        report.setReportedBy(student);
        report.setStatus(Enums.FaultStatus.RESOLVED);
        when(reports.findById(8L)).thenReturn(Optional.of(report));
        assertThrows(ApiException.class,
                () -> service.resolve(admin, 8L, new Dtos.ResolveFaultReportRequest(null)));
    }
}
