package com.campus.smartparking;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.Payment;
import com.campus.smartparking.repository.BookingRepository;
import com.campus.smartparking.repository.PaymentRepository;
import com.campus.smartparking.service.ApiException;
import com.campus.smartparking.service.NotificationService;
import com.campus.smartparking.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Simulated payments: amount + fine, one success per booking, honest guards. */
class PaymentServiceTests {

    private PaymentRepository payments;
    private BookingRepository bookings;
    private NotificationService notifications;
    private PaymentService service;
    private AppUser student;
    private Booking booking;

    @BeforeEach
    void setUp() {
        payments = mock(PaymentRepository.class);
        bookings = mock(BookingRepository.class);
        notifications = mock(NotificationService.class);
        service = new PaymentService(payments, bookings, notifications);

        student = new AppUser();
        student.setId(1L);
        student.setCampusId("STU-2026-001");
        student.setRole(Enums.Role.STUDENT);

        booking = new Booking();
        booking.setId(10L);
        booking.setBookingCode("BKG-1042");
        booking.setUser(student);
        booking.setStatus(Enums.BookingStatus.COMPLETED);
        booking.setAmount(new BigDecimal("80"));
        booking.setFineAmount(new BigDecimal("50"));

        when(bookings.findById(10L)).thenReturn(Optional.of(booking));
        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void payingChargesBookingAmountPlusOverstayFineAndNotifies() {
        Payment payment = service.pay(student, new Dtos.CreatePaymentRequest(10L, "wallet"));

        assertEquals(new BigDecimal("130"), payment.getAmount());
        assertEquals("WALLET", payment.getMethod());
        assertEquals(Enums.PaymentStatus.SUCCESS, payment.getStatus());
        assertNotNull(payment.getTransactionId());
        assertNotNull(payment.getPaidAt());
        verify(notifications).notify(eq(student), eq("Payment successful"), any(), eq("PAYMENT"));
    }

    @Test
    void secondPaymentForSameBookingIsConflictNotDoubleCharge() {
        when(payments.existsByBookingAndStatus(booking, Enums.PaymentStatus.SUCCESS)).thenReturn(true);

        ApiException error = assertThrows(ApiException.class,
                () -> service.pay(student, new Dtos.CreatePaymentRequest(10L, "UPI")));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        verify(payments, never()).save(any());
    }

    @Test
    void cancelledBookingAndUnknownMethodAreRejected() {
        booking.setStatus(Enums.BookingStatus.CANCELLED);
        ApiException cancelled = assertThrows(ApiException.class,
                () -> service.pay(student, new Dtos.CreatePaymentRequest(10L, "UPI")));
        assertEquals(HttpStatus.BAD_REQUEST, cancelled.getStatus());

        booking.setStatus(Enums.BookingStatus.CONFIRMED);
        ApiException badMethod = assertThrows(ApiException.class,
                () -> service.pay(student, new Dtos.CreatePaymentRequest(10L, "CASH")));
        assertEquals(HttpStatus.BAD_REQUEST, badMethod.getStatus());
        verify(payments, never()).save(any());
    }

    @Test
    void anotherUsersBookingCannotBePaid() {
        AppUser other = new AppUser();
        other.setId(2L);

        ApiException error = assertThrows(ApiException.class,
                () -> service.pay(other, new Dtos.CreatePaymentRequest(10L, "UPI")));

        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatus());
        verify(payments, never()).save(any());
    }
}
