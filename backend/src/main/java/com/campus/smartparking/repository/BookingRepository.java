package com.campus.smartparking.repository;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByUserOrderByCreatedAtDesc(AppUser user);
    List<Booking> findByStatus(com.campus.smartparking.entity.Enums.BookingStatus status);
    Optional<Booking> findByBookingCodeIgnoreCase(String bookingCode);
    long countByCreatedAtAfter(LocalDateTime since);

    @Query("select coalesce(sum(b.amount), 0) from Booking b where b.createdAt >= :since and b.status <> com.campus.smartparking.entity.Enums.BookingStatus.CANCELLED")
    BigDecimal sumAmountSince(@Param("since") LocalDateTime since);

    @Query("select function('hour', b.startTime), count(b) from Booking b group by function('hour', b.startTime) order by function('hour', b.startTime)")
    List<Object[]> countByStartHour();
}
