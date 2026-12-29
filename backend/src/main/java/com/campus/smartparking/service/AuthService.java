package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.Vehicle;
import com.campus.smartparking.repository.UserRepository;
import com.campus.smartparking.repository.VehicleRepository;
import com.campus.smartparking.security.JwtUtil;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository users;
    private final VehicleRepository vehicles;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final NotificationService notificationService;

    public AuthService(UserRepository users, VehicleRepository vehicles,
                       PasswordEncoder passwordEncoder, JwtUtil jwtUtil,
                       NotificationService notificationService) {
        this.users = users;
        this.vehicles = vehicles;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.notificationService = notificationService;
    }

    @Transactional
    public Dtos.AuthResponse register(Dtos.RegisterRequest request) {
        String campusId = request.campusId().trim().toUpperCase();
        Enums.Role role;
        try {
            role = Enums.Role.fromCampusId(campusId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest(ex.getMessage()
                    + " (for example STU-2026-002 for a student or STF-2026-002 for staff)");
        }
        if (role == Enums.Role.ADMIN) {
            throw ApiException.badRequest(
                    "Admin accounts cannot be self-registered. Register with a student (STU-) or staff (STF-) campus ID.");
        }
        if (request.role() != null && request.role() != role) {
            throw ApiException.badRequest("Selected role " + request.role()
                    + " does not match campus ID " + campusId + " (" + role + "). Check the ID prefix.");
        }
        if (users.existsByCampusIdIgnoreCase(campusId)) {
            throw ApiException.conflict("Campus ID " + campusId
                    + " is already registered. Login with that ID, or register with a different campus ID.");
        }
        String vehicleNumber = normalizeVehicleNumber(request.vehicleNumber());
        if (vehicleNumber != null && vehicles.existsByRegistrationNumberIgnoreCase(vehicleNumber)) {
            throw ApiException.conflict("Vehicle " + vehicleNumber
                    + " is already registered to another account.");
        }

        AppUser user = new AppUser();
        user.setCampusId(campusId);
        user.setFullName(request.fullName().trim());
        user.setEmail(blankToNull(request.email()));
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(role);
        user.setDepartment(blankToNull(request.department()));
        user.setPhone(blankToNull(request.phone()));
        user.setAccessiblePermit(Boolean.TRUE.equals(request.accessiblePermit()));
        user = users.save(user);

        if (vehicleNumber != null) {
            Vehicle vehicle = new Vehicle();
            vehicle.setUser(user);
            vehicle.setRegistrationNumber(vehicleNumber);
            vehicle.setModel(blankToNull(request.vehicleModel()));
            vehicle.setFuelType(request.fuelType() != null ? request.fuelType() : Enums.FuelType.PETROL);
            vehicle.setCategory(request.vehicleCategory() != null
                    ? request.vehicleCategory() : Enums.VehicleCategory.FOUR_WHEELER);
            vehicles.save(vehicle);
        }

        notificationService.notify(user, "Welcome to CampusPark EV",
                "Your " + role + " account " + campusId + " is ready. Book a slot or charger to get started.",
                "SYSTEM");
        return new Dtos.AuthResponse(jwtUtil.generateToken(user), userResponse(user));
    }

    /**
     * Update the logged-in user's editable profile fields and primary
     * vehicle. Campus ID, role and Green Points never change here.
     */
    @Transactional
    public Dtos.UserResponse updateProfile(AppUser user, Dtos.UpdateProfileRequest request) {
        String vehicleNumber = normalizeVehicleNumber(request.vehicleNumber());
        Vehicle existing = vehicles.findByUserOrderByIdAsc(user).stream().findFirst().orElse(null);
        if (vehicleNumber != null) {
            vehicles.findByRegistrationNumberIgnoreCase(vehicleNumber)
                    .filter(other -> existing == null || !other.getId().equals(existing.getId()))
                    .ifPresent(other -> {
                        throw ApiException.conflict("Vehicle " + vehicleNumber
                                + " is already registered to another account.");
                    });
        }

        user.setFullName(request.fullName().trim());
        user.setEmail(blankToNull(request.email()));
        user.setDepartment(blankToNull(request.department()));
        user.setPhone(blankToNull(request.phone()));
        // Null (an older client that does not send the field) keeps the
        // saved value instead of silently removing the permit.
        if (request.accessiblePermit() != null) {
            user.setAccessiblePermit(request.accessiblePermit());
        }
        users.save(user);

        if (vehicleNumber == null) {
            if (existing != null) {
                vehicles.delete(existing);
            }
        } else {
            Vehicle vehicle = existing != null ? existing : new Vehicle();
            vehicle.setUser(user);
            vehicle.setRegistrationNumber(vehicleNumber);
            vehicle.setModel(blankToNull(request.vehicleModel()));
            vehicle.setFuelType(request.fuelType() != null ? request.fuelType()
                    : existing != null ? existing.getFuelType() : Enums.FuelType.PETROL);
            vehicle.setCategory(request.vehicleCategory() != null ? request.vehicleCategory()
                    : existing != null ? existing.getCategory() : Enums.VehicleCategory.FOUR_WHEELER);
            vehicles.save(vehicle);
        }
        return userResponse(user);
    }

    /** Full profile including structured vehicle fields for the profile page. */
    public Dtos.UserResponse userResponse(AppUser user) {
        Vehicle vehicle = vehicles.findByUserOrderByIdAsc(user).stream().findFirst().orElse(null);
        String label = vehicle == null ? null
                : vehicle.getRegistrationNumber()
                        + (vehicle.getModel() != null && !vehicle.getModel().isBlank()
                                ? " · " + vehicle.getModel() : "");
        return new Dtos.UserResponse(user.getId(), user.getCampusId(), user.getFullName(),
                user.getEmail(), user.getRole(), user.getDepartment(), user.getPhone(),
                user.getGreenPoints(), label,
                vehicle != null ? vehicle.getRegistrationNumber() : null,
                vehicle != null ? vehicle.getModel() : null,
                vehicle != null ? vehicle.getFuelType() : null,
                vehicle != null ? vehicle.getCategory() : null,
                user.isAccessiblePermit());
    }

    @Transactional(readOnly = true)
    public Dtos.AuthResponse login(Dtos.LoginRequest request) {
        AppUser user = users.findByCampusIdIgnoreCase(request.campusId().trim())
                .orElseThrow(() -> ApiException.unauthorized("Invalid campus ID or password"));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("Invalid campus ID or password");
        }
        return new Dtos.AuthResponse(jwtUtil.generateToken(user), userResponse(user));
    }

    private static String normalizeVehicleNumber(String value) {
        String trimmed = blankToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
