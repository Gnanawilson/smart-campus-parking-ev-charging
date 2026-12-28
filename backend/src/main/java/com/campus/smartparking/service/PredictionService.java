package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.repository.ParkingZoneRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Next-hour availability prediction, one estimate per zone.
 *
 * <p>The model is deliberately simple and explainable (it must be defensible
 * in a viva, not a black box):
 *
 * <pre>
 * predictedFree = freeNow + expectedDepartures - expectedArrivals
 * expectedDepartures = occupied slots x departure rate for the next hour
 *                      (high at lunch / evening, low in the 9-11 AM peak)
 * expectedArrivals   = usable slots x 20% x peak factor of the next hour
 *                      (peak factor 1.0 at 9 AM, low at night)
 * </pre>
 *
 * Maintenance slots are excluded from "usable" because they can never be
 * booked. The result is clamped between 0 and the usable slot count.
 * Confidence is HIGH in steady hours and MEDIUM when the next hour crosses
 * into or out of a peak, because arrivals then change fastest.
 */
@Service
public class PredictionService {

    private final ParkingZoneRepository zones;

    public PredictionService(ParkingZoneRepository zones) {
        this.zones = zones;
    }

    @Transactional(readOnly = true)
    public Dtos.PredictionResponse predict() {
        return predictAt(LocalDateTime.now());
    }

    /** Visible for tests: predict as if "now" were the given time. */
    @Transactional(readOnly = true)
    public Dtos.PredictionResponse predictAt(LocalDateTime now) {
        LocalDateTime nextHour = now.plusHours(1);
        List<Dtos.ZonePrediction> predictions = zones.findAllByOrderByIdAsc().stream()
                .map(zone -> predictZone(zone, now, nextHour))
                .toList();
        String label = nextHour.format(DateTimeFormatter.ofPattern("h a", Locale.ENGLISH));
        return new Dtos.PredictionResponse(
                now.toString(), label, predictions,
                "Estimate from live occupancy + time-of-day peak factor: "
                        + "free now + expected departures - expected arrivals.");
    }

    static Dtos.ZonePrediction predictZone(ParkingZone zone, LocalDateTime now, LocalDateTime nextHour) {
        long total = zone.getSlots().size();
        long available = count(zone, Enums.SlotStatus.AVAILABLE);
        long occupied = count(zone, Enums.SlotStatus.OCCUPIED);
        long booked = count(zone, Enums.SlotStatus.BOOKED);
        long maintenance = count(zone, Enums.SlotStatus.MAINTENANCE);
        long usable = Math.max(0, total - maintenance);

        double nextPeak = peakFactor(nextHour.getHour());
        long departures = Math.round(occupied * departureRate(nextHour.getHour()) + booked * 0.05);
        long arrivals = Math.round(usable * 0.20 * nextPeak);
        long predictedFree = Math.max(0, Math.min(usable, available + departures - arrivals));
        long predictedOccupancy = usable == 0 ? 100
                : Math.round(((usable - predictedFree) * 100.0) / usable);

        String trend = predictedFree > available + 1 ? "EASING"
                : predictedFree < available - 1 ? "FILLING" : "STABLE";
        boolean crossingPeak = Math.abs(nextPeak - peakFactor(now.getHour())) >= 0.20;
        String confidence = crossingPeak ? "MEDIUM" : "HIGH";

        String hourLabel = nextHour.format(DateTimeFormatter.ofPattern("h a", Locale.ENGLISH));
        String reason = switch (trend) {
            case "FILLING" -> hourLabel + " is a busy arrival time, so about " + arrivals
                    + " vehicles are expected in and only " + departures + " out.";
            case "EASING" -> "More vehicles leave than arrive around " + hourLabel
                    + " (about " + departures + " out, " + arrivals + " in), so slots should free up.";
            default -> "Arrivals (about " + arrivals + ") and departures (about " + departures
                    + ") roughly balance around " + hourLabel + ".";
        };

        return new Dtos.ZonePrediction(zone.getId(), zone.getCode(), zone.getName(),
                total, available, predictedFree, predictedOccupancy,
                trend, confidence, reason);
    }

    private static long count(ParkingZone zone, Enums.SlotStatus status) {
        return zone.getSlots().stream().filter(s -> s.getStatus() == status).count();
    }

    /** How busy arrivals are in that hour: 1.0 = 9 AM peak, low at night. */
    static double peakFactor(int hour) {
        return switch (hour) {
            case 6 -> 0.35;
            case 7 -> 0.55;
            case 8 -> 0.85;
            case 9 -> 1.00;
            case 10 -> 0.95;
            case 11 -> 0.75;
            case 12 -> 0.60;
            case 13 -> 0.55;
            case 14 -> 0.60;
            case 15 -> 0.70;
            case 16 -> 0.85;
            case 17 -> 0.65;
            case 18 -> 0.45;
            default -> 0.25;
        };
    }

    /** Share of parked vehicles expected to leave during that hour. */
    static double departureRate(int hour) {
        if (hour >= 9 && hour < 11) return 0.12;          // morning peak: people stay in class
        if ((hour >= 12 && hour < 14) || (hour >= 16 && hour < 18)) return 0.35; // lunch / going home
        return 0.22;
    }
}
