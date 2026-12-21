package com.campus.smartparking.dto;

import com.campus.smartparking.entity.AppNotification;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.entity.Payment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Request/response DTOs (records) for the REST API. */
public final class Dtos {

    private Dtos() {
    }

    public record RegisterRequest(
            @NotBlank String campusId,
            @NotBlank String fullName,
            String email,
            @NotBlank @Size(min = 6, max = 72) String password,
            String department,
            String phone,
            String vehicleNumber,
            Enums.FuelType fuelType,
            Enums.VehicleCategory vehicleCategory) {
    }

    public record LoginRequest(@NotBlank String campusId, @NotBlank String password) {
    }

    public record UserResponse(Long id, String campusId, String fullName, String email,
                               Enums.Role role, String department, int greenPoints, String vehicle) {
        public static UserResponse from(AppUser user) {
            return from(user, null);
        }

        public static UserResponse from(AppUser user, String vehicle) {
            return new UserResponse(user.getId(), user.getCampusId(), user.getFullName(),
                    user.getEmail(), user.getRole(), user.getDepartment(), user.getGreenPoints(), vehicle);
        }
    }

    public record AuthResponse(String token, UserResponse user) {
    }

    public record SlotResponse(Long id, String code, Enums.SlotStatus status,
                               Enums.SlotType type, Enums.VehicleCategory vehicleCategory) {
        public static SlotResponse from(ParkingSlot slot) {
            return new SlotResponse(slot.getId(), slot.getCode(), slot.getStatus(),
                    slot.getType(), slot.getVehicleCategory());
        }
    }

    public record ZoneResponse(Long id, String code, String name, String description, String distance,
                               BigDecimal hourlyRate, BigDecimal peakRate,
                               long totalSlots, long availableSlots, List<SlotResponse> slots) {
        public static ZoneResponse from(ParkingZone zone) {
            List<SlotResponse> slots = zone.getSlots().stream().map(SlotResponse::from).toList();
            long available = zone.getSlots().stream()
                    .filter(s -> s.getStatus() == Enums.SlotStatus.AVAILABLE).count();
            return new ZoneResponse(zone.getId(), zone.getCode(), zone.getName(), zone.getDescription(),
                    zone.getDistance(), zone.getHourlyRate(), zone.getPeakRate(),
                    slots.size(), available, slots);
        }
    }

    public record ChargerResponse(Long id, String code, String zone, String connector, int powerKw,
                                  Enums.ChargerStatus status, BigDecimal pricePerKwh) {
        public static ChargerResponse from(EvCharger charger) {
            return new ChargerResponse(charger.getId(), charger.getCode(), charger.getZone().getName(),
                    charger.getConnector(), charger.getPowerKw(), charger.getStatus(), charger.getPricePerKwh());
        }
    }

    public record CreateBookingRequest(
            @NotNull Enums.BookingType type,
            String slotCode,
            String chargerCode,
            @NotNull LocalDateTime startTime,
            @Positive int durationHours) {
    }

    public record BookingResponse(Long id, String bookingCode, Enums.BookingType type,
                                  Enums.BookingStatus status, String slotCode, String chargerCode,
                                  String zoneName, LocalDateTime startTime, LocalDateTime endTime,
                                  BigDecimal amount, BigDecimal fineAmount, String qrCode) {
        public static BookingResponse from(Booking booking) {
            String zoneName = booking.getSlot() != null
                    ? booking.getSlot().getZone().getName()
                    : booking.getCharger() != null ? booking.getCharger().getZone().getName() : null;
            return new BookingResponse(booking.getId(), booking.getBookingCode(), booking.getType(),
                    booking.getStatus(),
                    booking.getSlot() != null ? booking.getSlot().getCode() : null,
                    booking.getCharger() != null ? booking.getCharger().getCode() : null,
                    zoneName, booking.getStartTime(), booking.getEndTime(),
                    booking.getAmount(), booking.getFineAmount(), booking.getQrCode());
        }
    }

    public record CreatePaymentRequest(@NotNull Long bookingId, @NotBlank String method) {
    }

    public record PaymentResponse(Long id, Long bookingId, BigDecimal amount, String method,
                                  Enums.PaymentStatus status, String transactionId, LocalDateTime paidAt) {
        public static PaymentResponse from(Payment payment) {
            return new PaymentResponse(payment.getId(), payment.getBooking().getId(), payment.getAmount(),
                    payment.getMethod(), payment.getStatus(), payment.getTransactionId(), payment.getPaidAt());
        }
    }

    public record NotificationResponse(Long id, String title, String message, String type,
                                       boolean read, LocalDateTime createdAt) {
        public static NotificationResponse from(AppNotification notification) {
            return new NotificationResponse(notification.getId(), notification.getTitle(),
                    notification.getMessage(), notification.getType(),
                    notification.isRead(), notification.getCreatedAt());
        }
    }

    public record ZoneOccupancy(String zone, long totalSlots, long availableSlots, long occupancyPercent) {
    }

    public record PeakHour(int hour, long bookings) {
    }

    public record AdminSummary(long totalSlots, long availableSlots, long occupiedSlots,
                               long totalChargers, long availableChargers,
                               long bookingsToday, BigDecimal revenueToday,
                               BigDecimal totalEnergyKwh,
                               List<ZoneOccupancy> zones, List<PeakHour> peakHours) {
    }
}
