package com.campus.smartparking.config;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.entity.Vehicle;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingZoneRepository;
import com.campus.smartparking.repository.UserRepository;
import com.campus.smartparking.repository.VehicleRepository;
import com.campus.smartparking.service.NotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Seeds demo data on first start so the project demos immediately:
 * student STU-2026-001, staff STF-2026-001, admin ADM-001 (password demo123),
 * four parking zones with slots, and six EV chargers.
 */
@Component
public class SeedDataLoader implements CommandLineRunner {

    private final UserRepository users;
    private final VehicleRepository vehicles;
    private final ParkingZoneRepository zones;
    private final EvChargerRepository chargers;
    private final PasswordEncoder passwordEncoder;
    private final NotificationService notificationService;
    private final boolean seedEnabled;

    public SeedDataLoader(UserRepository users, VehicleRepository vehicles,
                          ParkingZoneRepository zones, EvChargerRepository chargers,
                          PasswordEncoder passwordEncoder, NotificationService notificationService,
                          @Value("${app.seed.enabled:true}") boolean seedEnabled) {
        this.users = users;
        this.vehicles = vehicles;
        this.zones = zones;
        this.chargers = chargers;
        this.passwordEncoder = passwordEncoder;
        this.notificationService = notificationService;
        this.seedEnabled = seedEnabled;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (!seedEnabled || users.count() > 0) {
            return;
        }

        AppUser wilson = createUser("STU-2026-001", "Wilson", "Computer Science", 340);
        AppUser priya = createUser("STF-2026-001", "Dr. Priya Sharma", "CSE Faculty", 180);
        createUser("ADM-001", "Campus Admin", "Estate Office", 0);
        createVehicle(wilson, "TN-38-EV-2026", Enums.FuelType.EV, "Tata Nexon EV");
        createVehicle(priya, "TN-38-AB-4411", Enums.FuelType.PETROL, "Hyundai i20");

        ParkingZone blockA = createZone("BLOCK_A", "Block A",
                "Main academic block · 2 min walk to CSE labs", "120 m", "20", "30", "A", 24, 6);
        ParkingZone blockB = createZone("BLOCK_B", "Block B",
                "ECE / Mechanical block · near the canteen", "260 m", "20", "30", "B", 20, 5);
        ParkingZone library = createZone("LIBRARY", "Library",
                "Central library and auditorium side", "340 m", "15", "25", "L", 18, 6);
        ParkingZone hostel = createZone("HOSTEL", "Hostel",
                "Boys and girls hostel parking · overnight allowed", "520 m", "10", "15", "H", 22, 4);

        createCharger(blockA, "EV-A1", "CCS2", 60, "18", Enums.ChargerStatus.AVAILABLE);
        createCharger(blockA, "EV-A2", "Type 2", 22, "15", Enums.ChargerStatus.CHARGING);
        createCharger(blockB, "EV-B1", "CCS2", 60, "18", Enums.ChargerStatus.AVAILABLE);
        createCharger(library, "EV-L1", "Type 2", 22, "15", Enums.ChargerStatus.BOOKED);
        createCharger(hostel, "EV-H1", "Type 2", 11, "12", Enums.ChargerStatus.AVAILABLE);
        createCharger(hostel, "EV-H2", "CCS2", 30, "16", Enums.ChargerStatus.MAINTENANCE);

        notificationService.notify(wilson, "Welcome to CampusPark EV",
                "Demo account ready. Try the Park + Charge bundle in Block A.", "SYSTEM");
    }

    private AppUser createUser(String campusId, String name, String department, int greenPoints) {
        AppUser user = new AppUser();
        user.setCampusId(campusId);
        user.setFullName(name);
        user.setDepartment(department);
        user.setRole(Enums.Role.fromCampusId(campusId));
        user.setPasswordHash(passwordEncoder.encode("demo123"));
        user.setGreenPoints(greenPoints);
        return users.save(user);
    }

    private void createVehicle(AppUser user, String number, Enums.FuelType fuel, String model) {
        Vehicle vehicle = new Vehicle();
        vehicle.setUser(user);
        vehicle.setRegistrationNumber(number);
        vehicle.setFuelType(fuel);
        vehicle.setCategory(Enums.VehicleCategory.FOUR_WHEELER);
        vehicle.setModel(model);
        vehicles.save(vehicle);
    }

    private ParkingZone createZone(String code, String name, String description, String distance,
                                   String hourlyRate, String peakRate, String prefix,
                                   int slotCount, int evEvery) {
        ParkingZone zone = new ParkingZone();
        zone.setCode(code);
        zone.setName(name);
        zone.setDescription(description);
        zone.setDistance(distance);
        zone.setHourlyRate(new BigDecimal(hourlyRate));
        zone.setPeakRate(new BigDecimal(peakRate));

        List<Enums.SlotStatus> pattern = List.of(
                Enums.SlotStatus.OCCUPIED, Enums.SlotStatus.AVAILABLE, Enums.SlotStatus.AVAILABLE,
                Enums.SlotStatus.BOOKED, Enums.SlotStatus.AVAILABLE, Enums.SlotStatus.OCCUPIED,
                Enums.SlotStatus.AVAILABLE, Enums.SlotStatus.AVAILABLE, Enums.SlotStatus.MAINTENANCE,
                Enums.SlotStatus.BOOKED, Enums.SlotStatus.AVAILABLE, Enums.SlotStatus.OCCUPIED);
        for (int i = 1; i <= slotCount; i++) {
            ParkingSlot slot = new ParkingSlot();
            slot.setZone(zone);
            slot.setCode(prefix + "-" + String.format("%02d", i));
            // Offset by one so the EV bays (every evEvery-th slot) are not
            // all seeded OCCUPIED: the smart recommendation needs a free
            // EV bay near Block A to demo properly.
            slot.setStatus(pattern.get(i % pattern.size()));
            slot.setType(i % evEvery == 0 ? Enums.SlotType.EV
                    : i % 9 == 0 ? Enums.SlotType.ACCESSIBLE : Enums.SlotType.STANDARD);
            // EV charging bays are car-sized; other every-5th slots are bikes.
            slot.setVehicleCategory(i % 5 == 0 && slot.getType() != Enums.SlotType.EV
                    ? Enums.VehicleCategory.TWO_WHEELER : Enums.VehicleCategory.FOUR_WHEELER);
            zone.getSlots().add(slot);
        }
        return zones.save(zone);
    }

    private void createCharger(ParkingZone zone, String code, String connector, int powerKw,
                               String pricePerKwh, Enums.ChargerStatus status) {
        EvCharger charger = new EvCharger();
        charger.setZone(zone);
        charger.setCode(code);
        charger.setConnector(connector);
        charger.setPowerKw(powerKw);
        charger.setPricePerKwh(new BigDecimal(pricePerKwh));
        charger.setStatus(status);
        chargers.save(charger);
    }
}
