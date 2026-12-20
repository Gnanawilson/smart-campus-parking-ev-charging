package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingSlotRepository;
import com.campus.smartparking.repository.ParkingZoneRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class AdminService {

    private final ParkingZoneRepository zones;
    private final ParkingSlotRepository slots;
    private final EvChargerRepository chargers;
    private final BookingRepository bookings;
    private final ChargingSessionRepository chargingSessions;

    public AdminService(ParkingZoneRepository zones, ParkingSlotRepository slots,
                        EvChargerRepository chargers, BookingRepository bookings,
                        ChargingSessionRepository chargingSessions) {
        this.zones = zones;
        this.slots = slots;
        this.chargers = chargers;
        this.bookings = bookings;
        this.chargingSessions = chargingSessions;
    }

    @Transactional(readOnly = true)
    public Dtos.AdminSummary summary() {
        long totalSlots = slots.count();
        long available = slots.countByStatus(Enums.SlotStatus.AVAILABLE);
        long occupied = slots.countByStatus(Enums.SlotStatus.OCCUPIED);

        List<Dtos.ZoneOccupancy> zoneOccupancy = zones.findAllByOrderByIdAsc().stream()
                .map(zone -> {
                    long total = zone.getSlots().size();
                    long free = zone.getSlots().stream()
                            .filter(s -> s.getStatus() == Enums.SlotStatus.AVAILABLE).count();
                    long percent = total == 0 ? 0 : Math.round((total - free) * 100.0 / total);
                    return new Dtos.ZoneOccupancy(zone.getName(), total, free, percent);
                })
                .toList();

        List<Dtos.PeakHour> peakHours = bookings.countByStartHour().stream()
                .map(row -> new Dtos.PeakHour(((Number) row[0]).intValue(), ((Number) row[1]).longValue()))
                .toList();

        return new Dtos.AdminSummary(
                totalSlots, available, occupied,
                chargers.count(), chargers.countByStatus(Enums.ChargerStatus.AVAILABLE),
                bookings.countByCreatedAtAfter(LocalDate.now().atStartOfDay()),
                bookings.sumAmountSince(LocalDate.now().atStartOfDay()),
                chargingSessions.totalEnergyDelivered(),
                zoneOccupancy, peakHours);
    }
}
