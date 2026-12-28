package com.campus.smartparking;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.repository.ParkingZoneRepository;
import com.campus.smartparking.service.PredictionService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Next-hour prediction: free now + expected departures - expected arrivals,
 * driven by the time-of-day peak factor. Deterministic via predictAt.
 */
class PredictionServiceTests {

    private ParkingZone zone(String code, int available, int occupied, int booked, int maintenance) {
        ParkingZone zone = new ParkingZone();
        zone.setId(1L);
        zone.setCode(code);
        zone.setName(code);
        int n = 0;
        n = add(zone, n, available, Enums.SlotStatus.AVAILABLE);
        n = add(zone, n, occupied, Enums.SlotStatus.OCCUPIED);
        n = add(zone, n, booked, Enums.SlotStatus.BOOKED);
        add(zone, n, maintenance, Enums.SlotStatus.MAINTENANCE);
        return zone;
    }

    private int add(ParkingZone zone, int start, int count, Enums.SlotStatus status) {
        for (int i = 0; i < count; i++) {
            ParkingSlot slot = new ParkingSlot();
            slot.setZone(zone);
            slot.setCode("S-" + (start + i));
            slot.setStatus(status);
            zone.getSlots().add(slot);
        }
        return start + count;
    }

    private Dtos.ZonePrediction predict(ParkingZone zone, LocalDateTime now) {
        ParkingZoneRepository zones = mock(ParkingZoneRepository.class);
        when(zones.findAllByOrderByIdAsc()).thenReturn(List.of(zone));
        return new PredictionService(zones).predictAt(now).zones().get(0);
    }

    @Test
    void morningPeakFillsTheZone() {
        // 8:30 AM -> next hour 9 AM is the peak: arrivals beat departures.
        Dtos.ZonePrediction p = predict(zone("BLOCK_A", 10, 8, 2, 0),
                LocalDateTime.of(2026, 12, 28, 8, 30));
        assertEquals(10, p.availableNow());
        // departures = round(8*0.12 + 2*0.05) = 1; arrivals = round(20*0.20*1.0) = 4
        assertEquals(7, p.predictedFreeNextHour());
        assertEquals("FILLING", p.trend());
        assertTrue(p.reason().contains("9 AM"));
    }

    @Test
    void lunchHourEasesTheZone() {
        // 11:30 AM -> next hour 12 PM: many departures, fewer arrivals.
        Dtos.ZonePrediction p = predict(zone("BLOCK_A", 4, 14, 2, 0),
                LocalDateTime.of(2026, 12, 28, 11, 30));
        // departures = round(14*0.35 + 2*0.05) = 5; arrivals = round(20*0.20*0.60) = 2
        assertEquals(7, p.predictedFreeNextHour());
        assertEquals("EASING", p.trend());
    }

    @Test
    void predictionNeverGoesBelowZeroOrAboveUsableSlots() {
        // Nearly full at peak: predicted free clamps at 0, never negative.
        Dtos.ZonePrediction full = predict(zone("BLOCK_A", 0, 19, 1, 0),
                LocalDateTime.of(2026, 12, 28, 8, 30));
        assertEquals(0, full.predictedFreeNextHour());
        assertEquals(100, full.predictedOccupancyPercent());

        // Maintenance slots are not usable, so they cap the prediction.
        Dtos.ZonePrediction empty = predict(zone("HOSTEL", 16, 0, 0, 4),
                LocalDateTime.of(2026, 12, 28, 22, 30));
        assertTrue(empty.predictedFreeNextHour() <= 16);
        assertEquals(20, empty.totalSlots());
    }

    @Test
    void confidenceDropsWhenCrossingIntoPeak() {
        // 7:30 -> 8 AM crosses toward the peak: MEDIUM. 9:30 -> 10 AM steady peak: HIGH.
        assertEquals("MEDIUM", predict(zone("BLOCK_A", 10, 10, 0, 0),
                LocalDateTime.of(2026, 12, 28, 7, 30)).confidence());
        assertEquals("HIGH", predict(zone("BLOCK_A", 10, 10, 0, 0),
                LocalDateTime.of(2026, 12, 28, 9, 30)).confidence());
    }
}
