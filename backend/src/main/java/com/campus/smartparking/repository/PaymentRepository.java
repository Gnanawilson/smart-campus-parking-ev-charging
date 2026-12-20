package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByUserOrderByCreatedAtDesc(AppUser user);
}
