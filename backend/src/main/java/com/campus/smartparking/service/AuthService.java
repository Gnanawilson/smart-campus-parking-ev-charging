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
            throw ApiException.badRequest(ex.getMessage());
        }
        if (users.existsByCampusIdIgnoreCase(campusId)) {
            throw ApiException.conflict("Campus ID " + campusId + " is already registered");
        }

        AppUser user = new AppUser();
        user.setCampusId(campusId);
        user.setFullName(request.fullName().trim());
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(role);
        user.setDepartment(request.department());
        user.setPhone(request.phone());
        user = users.save(user);

        if (request.vehicleNumber() != null && !request.vehicleNumber().isBlank()) {
            if (vehicles.existsByRegistrationNumberIgnoreCase(request.vehicleNumber().trim())) {
                throw ApiException.conflict("Vehicle " + request.vehicleNumber() + " is already registered");
            }
            Vehicle vehicle = new Vehicle();
            vehicle.setUser(user);
            vehicle.setRegistrationNumber(request.vehicleNumber().trim().toUpperCase());
            vehicle.setFuelType(request.fuelType() != null ? request.fuelType() : Enums.FuelType.PETROL);
            vehicle.setCategory(request.vehicleCategory() != null
                    ? request.vehicleCategory() : Enums.VehicleCategory.FOUR_WHEELER);
            vehicles.save(vehicle);
        }

        notificationService.notify(user, "Welcome to CampusPark EV",
                "Your " + role + " account " + campusId + " is ready. Book a slot or charger to get started.",
                "SYSTEM");
        return new Dtos.AuthResponse(jwtUtil.generateToken(user), Dtos.UserResponse.from(user));
    }

    @Transactional(readOnly = true)
    public Dtos.AuthResponse login(Dtos.LoginRequest request) {
        AppUser user = users.findByCampusIdIgnoreCase(request.campusId().trim())
                .orElseThrow(() -> ApiException.unauthorized("Invalid campus ID or password"));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("Invalid campus ID or password");
        }
        return new Dtos.AuthResponse(jwtUtil.generateToken(user), Dtos.UserResponse.from(user));
    }
}
