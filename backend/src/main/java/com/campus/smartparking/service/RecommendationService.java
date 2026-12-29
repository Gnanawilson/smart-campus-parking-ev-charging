package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.entity.Vehicle;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingZoneRepository;
import com.campus.smartparking.repository.VehicleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Smart slot recommendation (23 Dec slice).
 *
 * <p>Scores every AVAILABLE slot in the live database for the logged-in
 * user and returns the best one with a short human reason. The score is a
 * transparent weighted sum, not a black box, so it can be explained in a
 * viva:
 *
 * <ul>
 *   <li>EV match (+20): an EV/hybrid vehicle prefers an EV bay; a petrol or
 *       diesel vehicle is never sent to an EV bay while a normal bay is
 *       free, so charging bays stay available for EVs.</li>
 *   <li>Free charger in the zone (+10, EV vehicles only): the Park + Charge
 *       bundle can actually be booked there.</li>
 *   <li>Distance (up to +30): nearer zones score higher
 *       (30 - metres/25, floored at 0).</li>
 *   <li>Zone availability (up to +30): free ratio x 20 plus the free-slot
 *       count capped at 10, so the user is sent where finding the slot is
 *       easiest right now.</li>
 *   <li>Price (up to +15): cheaper hourly rate scores higher
 *       (15 - rate/2, floored at 0).</li>
 * </ul>
 *
 * <p>Hard rules (never recommended): slots that are not AVAILABLE,
 * ACCESSIBLE bays for users without an accessible permit on their profile
 * (permit holders get a +15 accessible-bay bonus, so the bay reserved for
 * them is preferred), STAFF_RESERVED bays for students, and slots whose
 * vehicle category does not match the user's saved vehicle.
 */
@Service
public class RecommendationService {

    private final ParkingZoneRepository zones;
    private final VehicleRepository vehicles;
    private final EvChargerRepository chargers;

    public RecommendationService(ParkingZoneRepository zones, VehicleRepository vehicles,
                                 EvChargerRepository chargers) {
        this.zones = zones;
        this.vehicles = vehicles;
        this.chargers = chargers;
    }

    private record Scored(ParkingZone zone, ParkingSlot slot, double score,
                          List<String> reasons, long zoneAvailable, long zoneTotal) {
    }

    @Transactional(readOnly = true)
    public Dtos.RecommendationResponse recommend(AppUser user) {
        Vehicle vehicle = vehicles.findByUserOrderByIdAsc(user).stream().findFirst().orElse(null);
        Enums.FuelType fuel = vehicle != null ? vehicle.getFuelType() : null;
        Enums.VehicleCategory category = vehicle != null ? vehicle.getCategory() : null;
        boolean electric = fuel == Enums.FuelType.EV || fuel == Enums.FuelType.HYBRID;
        String basedOn = vehicle != null
                ? "Based on your saved vehicle: " + vehicle.getRegistrationNumber()
                        + " (" + fuel + ", "
                        + (category == Enums.VehicleCategory.TWO_WHEELER ? "two-wheeler" : "four-wheeler") + ")"
                : "No vehicle saved yet — add it in Profile and the pick will match your fuel type and vehicle size.";

        List<ParkingZone> allZones = zones.findAllByOrderByIdAsc();
        List<EvCharger> allChargers = chargers.findAllByOrderByIdAsc();

        List<Scored> scored = score(user, allZones, allChargers, electric, category, false);
        boolean relaxedEvRule = false;
        if (scored.isEmpty() && !electric) {
            // Only EV bays are left: recommend one rather than nothing, and
            // say plainly in the reason that this is the fallback.
            scored = score(user, allZones, allChargers, electric, category, true);
            relaxedEvRule = !scored.isEmpty();
        }

        if (scored.isEmpty()) {
            return new Dtos.RecommendationResponse(false, null, null, null, null, null, null,
                    null, null, 0, 0, 0,
                    user.isAccessiblePermit()
                            ? "No suitable slot is free right now, including the accessible bays. "
                                    + "Please check again in a few minutes."
                            : "No suitable slot is free right now. Accessible bays are kept free for "
                                    + "permit holders, so they are not recommended here. "
                                    + "Please check again in a few minutes.",
                    List.of(), basedOn, List.of());
        }

        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparing(s -> s.slot().getCode()));

        Scored best = scored.get(0);
        List<Dtos.RecommendationResponse> alternatives = new ArrayList<>();
        for (Scored candidate : scored.subList(1, scored.size())) {
            if (alternatives.size() >= 2) break;
            // Prefer alternatives in a different zone so the user gets a real choice.
            boolean sameZoneAsBest = candidate.zone().getId().equals(best.zone().getId());
            boolean zoneAlreadyOffered = alternatives.stream()
                    .anyMatch(a -> a.zoneId().equals(candidate.zone().getId()));
            if (sameZoneAsBest || zoneAlreadyOffered) continue;
            alternatives.add(toResponse(candidate, basedOn, relaxedEvRule, List.of()));
        }
        // If every other free slot is in the same zone, still offer the next best there.
        if (alternatives.isEmpty() && scored.size() > 1) {
            alternatives.add(toResponse(scored.get(1), basedOn, relaxedEvRule, List.of()));
        }

        return toResponse(best, basedOn, relaxedEvRule, alternatives);
    }

    private List<Scored> score(AppUser user, List<ParkingZone> allZones, List<EvCharger> allChargers,
                               boolean electric, Enums.VehicleCategory category, boolean allowEvBayForNonEv) {
        List<Scored> result = new ArrayList<>();
        for (ParkingZone zone : allZones) {
            long total = zone.getSlots().size();
            long available = zone.getSlots().stream()
                    .filter(s -> s.getStatus() == Enums.SlotStatus.AVAILABLE).count();
            boolean freeChargerInZone = allChargers.stream()
                    .anyMatch(c -> c.getZone().getId().equals(zone.getId())
                            && c.getStatus() == Enums.ChargerStatus.AVAILABLE);
            int metres = parseMetres(zone.getDistance());

            for (ParkingSlot slot : zone.getSlots()) {
                if (!isEligible(user, slot, electric, category, allowEvBayForNonEv)) continue;

                double score = 0;
                List<String> reasons = new ArrayList<>();

                if (electric && slot.getType() == Enums.SlotType.EV) {
                    score += 20;
                    reasons.add("EV bay for your electric vehicle");
                }
                if (slot.getType() == Enums.SlotType.ACCESSIBLE) {
                    // Only permit holders reach here (see isEligible): prefer
                    // the bay reserved for them over a standard bay.
                    score += 15;
                    reasons.add("accessible bay reserved for permit holders like you");
                }
                if (electric && freeChargerInZone) {
                    score += 10;
                    reasons.add("a charger is free in this zone, so Park + Charge works");
                }
                double distancePoints = Math.max(0, 30 - metres / 25.0);
                score += distancePoints;
                if (metres > 0) {
                    reasons.add(zone.getName() + " is " + zone.getDistance() + " away");
                }
                double availabilityPoints = (total == 0 ? 0 : (double) available / total * 20)
                        + Math.min(available, 10);
                score += availabilityPoints;
                reasons.add(available + " of " + total + " slots free in " + zone.getName() + " right now");
                double pricePoints = Math.max(0, 15 - zone.getHourlyRate().doubleValue() / 2.0);
                score += pricePoints;
                reasons.add("₹" + zone.getHourlyRate().stripTrailingZeros().toPlainString() + "/hr");

                result.add(new Scored(zone, slot, score, reasons, available, total));
            }
        }
        return result;
    }

    private boolean isEligible(AppUser user, ParkingSlot slot, boolean electric,
                               Enums.VehicleCategory category, boolean allowEvBayForNonEv) {
        if (slot.getStatus() != Enums.SlotStatus.AVAILABLE) return false;
        // Accessible bays are reserved for permit holders (profile flag,
        // enforced again in BookingService when the booking is created).
        if (slot.getType() == Enums.SlotType.ACCESSIBLE && !user.isAccessiblePermit()) return false;
        if (slot.getType() == Enums.SlotType.STAFF_RESERVED && user.getRole() == Enums.Role.STUDENT) {
            return false;
        }
        // Keep EV bays for electric vehicles while any normal bay is free.
        if (slot.getType() == Enums.SlotType.EV && !electric && !allowEvBayForNonEv) return false;
        // A car must not be sent to a two-wheeler slot (and vice versa).
        if (category != null && slot.getVehicleCategory() != category) return false;
        return true;
    }

    private Dtos.RecommendationResponse toResponse(Scored scored, String basedOn,
                                                   boolean relaxedEvRule,
                                                   List<Dtos.RecommendationResponse> alternatives) {
        ParkingZone zone = scored.zone();
        ParkingSlot slot = scored.slot();
        List<String> reasons = new ArrayList<>(scored.reasons());
        if (relaxedEvRule && slot.getType() == Enums.SlotType.EV) {
            reasons.add(0, "only EV bays are free right now, so this is the fallback pick");
        }
        String reason = String.join(" · ", reasons);
        reason = Character.toUpperCase(reason.charAt(0)) + reason.substring(1) + ".";
        double roundedScore = BigDecimal.valueOf(scored.score())
                .setScale(1, RoundingMode.HALF_UP).doubleValue();
        return new Dtos.RecommendationResponse(true, slot.getCode(), zone.getId(), zone.getCode(),
                zone.getName(), slot.getType(), slot.getVehicleCategory(), zone.getDistance(),
                zone.getHourlyRate(), scored.zoneAvailable(), scored.zoneTotal(), roundedScore,
                reason, reasons, basedOn, alternatives);
    }

    /** Zone distance is stored as display text like "120 m" or "1.2 km". */
    static int parseMetres(String distance) {
        if (distance == null || distance.isBlank()) return 0;
        String text = distance.trim().toLowerCase();
        try {
            double value = Double.parseDouble(text.replaceAll("[^0-9.]", ""));
            return (int) Math.round(text.contains("km") ? value * 1000 : value);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
