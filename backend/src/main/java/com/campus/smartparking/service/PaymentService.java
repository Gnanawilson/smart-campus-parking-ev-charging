package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.Payment;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class PaymentService {

    /** Simulated methods accepted until a real gateway is connected. */
    static final Set<String> ALLOWED_METHODS = Set.of("WALLET", "UPI", "CARD", "RAZORPAY_TEST");

    private final PaymentRepository payments;
    private final BookingRepository bookings;
    private final NotificationService notificationService;

    public PaymentService(PaymentRepository payments, BookingRepository bookings,
                          NotificationService notificationService) {
        this.payments = payments;
        this.bookings = bookings;
        this.notificationService = notificationService;
    }

    /**
     * Simulated payment (wallet/UPI/card/Razorpay test mode). In production
     * this is where the gateway order + signature verification would happen;
     * the payment record and flow stay the same.
     */
    @Transactional
    public Payment pay(AppUser user, Dtos.CreatePaymentRequest request) {
        Booking booking = bookings.findById(request.bookingId())
                .orElseThrow(() -> ApiException.notFound("Booking " + request.bookingId() + " not found"));
        if (!booking.getUser().getId().equals(user.getId())) {
            throw ApiException.unauthorized("This booking belongs to another user");
        }
        if (booking.getStatus() == Enums.BookingStatus.CANCELLED
                || booking.getStatus() == Enums.BookingStatus.NO_SHOW) {
            throw ApiException.badRequest("A " + booking.getStatus().name().toLowerCase().replace('_', '-')
                    + " booking cannot be paid");
        }
        String method = request.method() == null ? "" : request.method().trim().toUpperCase();
        if (!ALLOWED_METHODS.contains(method)) {
            throw ApiException.badRequest("Payment method must be WALLET, UPI, CARD or RAZORPAY_TEST");
        }
        // Idempotency guard: one successful payment per booking, so a
        // double tap / retry can never charge the user twice.
        if (payments.existsByBookingAndStatus(booking, Enums.PaymentStatus.SUCCESS)) {
            throw ApiException.conflict("Booking " + booking.getBookingCode() + " is already paid");
        }
        Payment payment = new Payment();
        payment.setUser(user);
        payment.setBooking(booking);
        payment.setAmount(booking.getAmount().add(booking.getFineAmount()));
        payment.setMethod(method);
        payment.setStatus(Enums.PaymentStatus.SUCCESS);
        payment.setTransactionId("TXN-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase());
        payment.setPaidAt(LocalDateTime.now());
        payment = payments.save(payment);

        notificationService.notify(user, "Payment successful",
                "Rs." + payment.getAmount() + " paid for " + booking.getBookingCode()
                        + " via " + payment.getMethod() + ".", "PAYMENT");
        return payment;
    }

    public List<Payment> myPayments(AppUser user) {
        return payments.findByUserOrderByCreatedAtDesc(user);
    }
}
