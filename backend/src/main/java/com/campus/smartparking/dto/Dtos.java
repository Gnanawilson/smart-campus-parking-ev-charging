package com.campus.smartparking.dto;

import com.campus.smartparking.entity.AppNotification;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.ChargerFaultReport;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.entity.ParkingSlot;
import com.campus.smartparking.entity.ParkingZone;
import com.campus.smartparking.entity.Payment;
import com.campus.smartparking.entity.WaitlistEntry;
import jakarta.validation.constraints.Email;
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

    /**
     * Self-registration for a new student or staff member. The role is
     * encoded in the campus ID prefix (STU- / STF-); if the client also
     * sends a role it must match that prefix. Admin accounts are never
     * self-registered.
     */
    public record RegisterRequest(
            @NotBlank(message = "Campus ID is required") @Size(max = 30) String campusId,
            @NotBlank(message = "Full name is required") @Size(max = 100) String fullName,
            Enums.Role role,
            @Email(message = "Enter a valid email address") @Size(max = 120) String email,
            @NotBlank(message = "Password is required")
            @Size(min = 6, max = 72, message = "Password must be at least 6 characters") String password,
            @Size(max = 100) String department,
            @Size(max = 20) String phone,
            @Size(max = 20) String vehicleNumber,
            @Size(max = 60) String vehicleModel,
            Enums.FuelType fuelType,
            Enums.VehicleCategory vehicleCategory,
            Boolean accessiblePermit) {
    }

    public record LoginRequest(@NotBlank String campusId, @NotBlank String password) {
    }

    /**
     * Editable profile fields. Campus ID, role and Green Points are
     * deliberately absent: they can never be changed from the profile page.
     * A blank vehicleNumber removes the saved vehicle.
     */
    public record UpdateProfileRequest(
            @NotBlank(message = "Full name is required") @Size(max = 100) String fullName,
            @Email(message = "Enter a valid email address") @Size(max = 120) String email,
            @Size(max = 100) String department,
            @Size(max = 20) String phone,
            @Size(max = 20) String vehicleNumber,
            @Size(max = 60) String vehicleModel,
            Enums.FuelType fuelType,
            Enums.VehicleCategory vehicleCategory,
            Boolean accessiblePermit) {
    }

    public record UserResponse(Long id, String campusId, String fullName, String email,
                               Enums.Role role, String department, String phone,
                               int greenPoints, String vehicle,
                               String vehicleNumber, String vehicleModel,
                               Enums.FuelType fuelType, Enums.VehicleCategory vehicleCategory,
                               boolean accessiblePermit) {
        public static UserResponse from(AppUser user) {
            return new UserResponse(user.getId(), user.getCampusId(), user.getFullName(),
                    user.getEmail(), user.getRole(), user.getDepartment(), user.getPhone(),
                    user.getGreenPoints(), null, null, null, null, null,
                    user.isAccessiblePermit());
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

    /**
     * Smart slot recommendation for the logged-in user, computed from live
     * slot/charger data and the user's saved vehicle. When {@code available}
     * is false no suitable slot is free and only {@code reason}/{@code basedOn}
     * are meaningful. {@code alternatives} holds up to two next-best picks.
     */
    public record RecommendationResponse(boolean available, String slotCode, Long zoneId,
                                         String zoneCode, String zoneName, Enums.SlotType slotType,
                                         Enums.VehicleCategory vehicleCategory, String distance,
                                         BigDecimal hourlyRate, long zoneAvailableSlots,
                                         long zoneTotalSlots, double score, String reason,
                                         List<String> reasons, String basedOn,
                                         List<RecommendationResponse> alternatives) {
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

    /** Pre-booking estimate: kWh and cost for a charger and charging time. */
    public record ChargingEstimateResponse(String chargerCode, int powerKw, int minutes,
                                           BigDecimal estimatedKwh, BigDecimal pricePerKwh,
                                           BigDecimal estimatedCost) {
    }

    /**
     * One EV charging session. While SCHEDULED, energyKwh/cost are the
     * booking estimate; once COMPLETED they are what was actually
     * delivered and billed. elapsedMinutes is live while CHARGING.
     */
    public record ChargingSessionResponse(Long id, Long bookingId, String bookingCode,
                                          String chargerCode, String zoneName,
                                          Enums.ChargingStatus status,
                                          LocalDateTime startedAt, LocalDateTime endedAt,
                                          long elapsedMinutes, BigDecimal energyKwh,
                                          BigDecimal cost, int greenPointsEarned) {
        public static ChargingSessionResponse from(ChargingSession session) {
            long elapsed = 0;
            if (session.getStartedAt() != null) {
                LocalDateTime end = session.getEndedAt() != null ? session.getEndedAt() : LocalDateTime.now();
                elapsed = Math.max(0, java.time.Duration.between(session.getStartedAt(), end).toMinutes());
            }
            return new ChargingSessionResponse(session.getId(), session.getBooking().getId(),
                    session.getBooking().getBookingCode(), session.getCharger().getCode(),
                    session.getCharger().getZone().getName(), session.getStatus(),
                    session.getStartedAt(), session.getEndedAt(), elapsed,
                    session.getEnergyKwh(), session.getCost(), session.getGreenPointsEarned());
        }
    }

    public record CreateFaultReportRequest(
            @NotNull Enums.FaultType faultType,
            @NotBlank(message = "Describe the fault") @Size(max = 500) String description) {
    }

    public record ResolveFaultReportRequest(@Size(max = 500) String note) {
    }

    public record FaultReportResponse(Long id, String chargerCode, String zoneName,
                                      Enums.ChargerStatus chargerStatus,
                                      String reportedByCampusId, String reportedByName,
                                      Enums.FaultType faultType, String description,
                                      Enums.FaultStatus status, LocalDateTime createdAt,
                                      LocalDateTime resolvedAt, String resolvedByCampusId,
                                      String resolutionNote) {
        public static FaultReportResponse from(ChargerFaultReport r) {
            return new FaultReportResponse(r.getId(), r.getCharger().getCode(),
                    r.getCharger().getZone().getName(), r.getCharger().getStatus(),
                    r.getReportedBy().getCampusId(), r.getReportedBy().getFullName(),
                    r.getFaultType(), r.getDescription(), r.getStatus(), r.getCreatedAt(),
                    r.getResolvedAt(),
                    r.getResolvedBy() != null ? r.getResolvedBy().getCampusId() : null,
                    r.getResolutionNote());
        }
    }

    /**
     * One waitlist entry. {@code position} is the 1-based queue position
     * while WAITING, and 0 once OFFERED (the slot freed up, your turn).
     */
    public record WaitlistEntryResponse(Long id, String slotCode, String zoneName,
                                        Enums.SlotStatus slotStatus,
                                        Enums.WaitlistStatus status, int position,
                                        LocalDateTime createdAt, LocalDateTime offeredAt) {
        public static WaitlistEntryResponse from(WaitlistEntry entry, int position) {
            return new WaitlistEntryResponse(entry.getId(), entry.getSlot().getCode(),
                    entry.getSlot().getZone().getName(), entry.getSlot().getStatus(),
                    entry.getStatus(), position, entry.getCreatedAt(), entry.getOfferedAt());
        }
    }

    public record CreatePaymentRequest(@NotNull Long bookingId, @NotBlank String method) {
    }

    public record PaymentResponse(Long id, Long bookingId, String bookingCode, BigDecimal amount,
                                  BigDecimal fineAmount, String method, Enums.PaymentStatus status,
                                  String transactionId, LocalDateTime paidAt) {
        public static PaymentResponse from(Payment payment) {
            Booking booking = payment.getBooking();
            return new PaymentResponse(payment.getId(), booking.getId(), booking.getBookingCode(),
                    payment.getAmount(), booking.getFineAmount(), payment.getMethod(),
                    payment.getStatus(), payment.getTransactionId(), payment.getPaidAt());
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

    /**
     * Next-hour availability prediction for one zone. {@code trend} is
     * FILLING / EASING / STABLE, {@code confidence} HIGH or MEDIUM, and
     * {@code reason} explains the estimate in plain words.
     */
    public record ZonePrediction(Long zoneId, String zoneCode, String zoneName,
                                 long totalSlots, long availableNow, long predictedFreeNextHour,
                                 long predictedOccupancyPercent, String trend,
                                 String confidence, String reason) {
    }

    public record PredictionResponse(String generatedAt, String nextHourLabel,
                                     List<ZonePrediction> zones, String modelNote) {
    }

    public record LeaderboardEntry(String name, String campusId, int greenPoints, boolean me) {
    }

    /**
     * Green Points summary: my points/level/rank, CO2 saved estimate from
     * completed charging sessions, and the campus top-5 leaderboard.
     */
    public record GreenSummary(int greenPoints, String level, int nextLevelAt, int pointsToNextLevel,
                               int rank, int totalRankedUsers, BigDecimal energyChargedKwh,
                               BigDecimal co2SavedKg, List<LeaderboardEntry> leaderboard) {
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
