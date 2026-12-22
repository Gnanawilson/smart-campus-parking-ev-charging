package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Vehicle;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface VehicleRepository extends JpaRepository<Vehicle, Long> {
    List<Vehicle> findByUserOrderByIdAsc(AppUser user);
    boolean existsByRegistrationNumberIgnoreCase(String registrationNumber);
    Optional<Vehicle> findByRegistrationNumberIgnoreCase(String registrationNumber);
}
