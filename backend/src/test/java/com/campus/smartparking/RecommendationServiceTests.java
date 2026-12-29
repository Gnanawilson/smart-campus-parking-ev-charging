package com.campus.smartparking;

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
import com.campus.smartparking.service.RecommendationService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Smart recommendation rules: EV match, reserved bays, category, fallback. */
class RecommendationServiceTests {

    private ParkingZone zone(long id, String name, String distance, String rate, ParkingSlot... slots) {
        ParkingZone zone = new ParkingZone();
        zone.setId(id);
        zone.setCode(name.toUpperCase().replace(' ', '_'));
        zone.setName(name);
        zone.setDistance(distance);
        zone.setHourlyRate(new BigDecimal(rate));
        zone.setPeakRate(new BigDecimal(rate));
        for (ParkingSlot slot : slots) {
            slot.setZone(zone);
            zone.getSlots().add(slot);
        }
        return zone;
    }

    private ParkingSlot slot(String code, Enums.SlotType type, Enums.VehicleCategory category) {
        ParkingSlot slot = new ParkingSlot();
        slot.setCode(code);
        slot.setType(type);
        slot.setVehicleCategory(category);
        slot.setStatus(Enums.SlotStatus.AVAILABLE);
        return slot;
    }

    private AppUser user(Enums.Role role) {
        AppUser user = new AppUser();
        user.setCampusId(role == Enums.Role.STAFF ? "STF-2026-001" : "STU-2026-001");
        user.setRole(role);
        return user;
    }

    private RecommendationService service(AppUser user, Vehicle vehicle,
                                          List<ParkingZone> zones, List<EvCharger> chargers) {
        ParkingZoneRepository zoneRepo = mock(ParkingZoneRepository.class);
        VehicleRepository vehicleRepo = mock(VehicleRepository.class);
        EvChargerRepository chargerRepo = mock(EvChargerRepository.class);
        when(zoneRepo.findAllByOrderByIdAsc()).thenReturn(zones);
        when(chargerRepo.findAllByOrderByIdAsc()).thenReturn(chargers);
        when(vehicleRepo.findByUserOrderByIdAsc(user))
                .thenReturn(vehicle == null ? List.of() : List.of(vehicle));
        return new RecommendationService(zoneRepo, vehicleRepo, chargerRepo);
    }

    private Vehicle vehicle(Enums.FuelType fuel, Enums.VehicleCategory category) {
        Vehicle vehicle = new Vehicle();
        vehicle.setRegistrationNumber("TN-38-TEST-1");
        vehicle.setFuelType(fuel);
        vehicle.setCategory(category);
        return vehicle;
    }

    @Test
    void evUserGetsEvBayAndNeverAccessibleBay() {
        AppUser student = user(Enums.Role.STUDENT);
        ParkingZone blockA = zone(1, "Block A", "120 m", "20",
                slot("A-01", Enums.SlotType.ACCESSIBLE, Enums.VehicleCategory.FOUR_WHEELER),
                slot("A-02", Enums.SlotType.STANDARD, Enums.VehicleCategory.FOUR_WHEELER),
                slot("A-03", Enums.SlotType.EV, Enums.VehicleCategory.FOUR_WHEELER));
        EvCharger charger = new EvCharger();
        charger.setZone(blockA);
        charger.setCode("EV-A1");
        charger.setStatus(Enums.ChargerStatus.AVAILABLE);

        Dtos.RecommendationResponse result = service(student,
                vehicle(Enums.FuelType.EV, Enums.VehicleCategory.FOUR_WHEELER),
                List.of(blockA), List.of(charger)).recommend(student);

        assertTrue(result.available());
        assertEquals("A-03", result.slotCode());
        assertTrue(result.reason().contains("EV bay"), result.reason());
        assertEquals(3, result.zoneAvailableSlots());
        assertEquals(3, result.zoneTotalSlots());
    }

    @Test
    void petrolUserIsNotSentToEvOrAccessibleBay() {
        AppUser staff = user(Enums.Role.STAFF);
        ParkingZone blockA = zone(1, "Block A", "120 m", "20",
                slot("A-01", Enums.SlotType.ACCESSIBLE, Enums.VehicleCategory.FOUR_WHEELER),
                slot("A-02", Enums.SlotType.EV, Enums.VehicleCategory.FOUR_WHEELER),
                slot("A-03", Enums.SlotType.STANDARD, Enums.VehicleCategory.FOUR_WHEELER));

        Dtos.RecommendationResponse result = service(staff,
                vehicle(Enums.FuelType.PETROL, Enums.VehicleCategory.FOUR_WHEELER),
                List.of(blockA), List.of()).recommend(staff);

        assertTrue(result.available());
        assertEquals("A-03", result.slotCode());
    }

    @Test
    void studentNeverGetsStaffReservedOrWrongCategorySlot() {
        AppUser student = user(Enums.Role.STUDENT);
        ParkingZone blockA = zone(1, "Block A", "120 m", "20",
                slot("A-01", Enums.SlotType.STAFF_RESERVED, Enums.VehicleCategory.FOUR_WHEELER),
                slot("A-02", Enums.SlotType.STANDARD, Enums.VehicleCategory.TWO_WHEELER),
                slot("A-03", Enums.SlotType.STANDARD, Enums.VehicleCategory.FOUR_WHEELER));

        Dtos.RecommendationResponse result = service(student,
                vehicle(Enums.FuelType.PETROL, Enums.VehicleCategory.FOUR_WHEELER),
                List.of(blockA), List.of()).recommend(student);

        assertEquals("A-03", result.slotCode());
    }

    @Test
    void noSuitableSlotReturnsHonestUnavailable() {
        AppUser student = user(Enums.Role.STUDENT);
        ParkingSlot occupied = slot("A-01", Enums.SlotType.STANDARD, Enums.VehicleCategory.FOUR_WHEELER);
        occupied.setStatus(Enums.SlotStatus.OCCUPIED);
        ParkingZone blockA = zone(1, "Block A", "120 m", "20",
                occupied,
                slot("A-02", Enums.SlotType.ACCESSIBLE, Enums.VehicleCategory.FOUR_WHEELER));

        Dtos.RecommendationResponse result = service(student,
                vehicle(Enums.FuelType.EV, Enums.VehicleCategory.FOUR_WHEELER),
                List.of(blockA), List.of()).recommend(student);

        assertFalse(result.available());
        assertTrue(result.reason().contains("No suitable slot"), result.reason());
    }

    @Test
    void permitHolderIsRecommendedAccessibleBay() {
        AppUser student = user(Enums.Role.STUDENT);
        student.setAccessiblePermit(true);
        ParkingZone blockA = zone(1, "Block A", "120 m", "20",
                slot("A-01", Enums.SlotType.ACCESSIBLE, Enums.VehicleCategory.FOUR_WHEELER),
                slot("A-02", Enums.SlotType.STANDARD, Enums.VehicleCategory.FOUR_WHEELER));

        Dtos.RecommendationResponse result = service(student,
                vehicle(Enums.FuelType.PETROL, Enums.VehicleCategory.FOUR_WHEELER),
                List.of(blockA), List.of()).recommend(student);

        assertTrue(result.available());
        assertEquals("A-01", result.slotCode());
        assertTrue(result.reason().toLowerCase().contains("accessible bay"), result.reason());
    }
}
