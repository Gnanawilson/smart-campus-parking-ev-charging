package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByCampusIdIgnoreCase(String campusId);
    boolean existsByCampusIdIgnoreCase(String campusId);
    java.util.List<AppUser> findByRole(com.campus.smartparking.entity.Enums.Role role);

    /** Green Points leaderboard order (students + staff; admin excluded by caller). */
    java.util.List<AppUser> findByRoleInOrderByGreenPointsDescIdAsc(
            java.util.Collection<com.campus.smartparking.entity.Enums.Role> roles);
}
