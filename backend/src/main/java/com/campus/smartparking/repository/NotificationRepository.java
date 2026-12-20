package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppNotification;
import com.campus.smartparking.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface NotificationRepository extends JpaRepository<AppNotification, Long> {
    List<AppNotification> findByUserOrderByCreatedAtDesc(AppUser user);
    long countByUserAndReadFalse(AppUser user);
}
