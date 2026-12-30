package com.campus.smartparking.controller;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.repository.EvChargerRepository;
import com.campus.smartparking.repository.ParkingZoneRepository;
import com.campus.smartparking.service.AdminService;
import com.campus.smartparking.service.AvailabilityEventService;
import com.campus.smartparking.service.AuthService;
import com.campus.smartparking.service.BookingService;
import com.campus.smartparking.service.ChargerFaultService;
import com.campus.smartparking.service.ChargingService;
import com.campus.smartparking.service.GreenPointsService;
import com.campus.smartparking.service.PredictionService;
import com.campus.smartparking.service.CurrentUserService;
import com.campus.smartparking.service.NotificationService;
import com.campus.smartparking.service.PaymentService;
import com.campus.smartparking.service.RecommendationService;
import com.campus.smartparking.service.WaitlistService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/** REST controllers for the first slice. Paths match the React API client. */
public final class Controllers {

    private Controllers() {
    }

    @RestController
    @RequestMapping("/api/auth")
    public static class AuthController {
        private final AuthService authService;
        private final CurrentUserService currentUser;

        public AuthController(AuthService authService, CurrentUserService currentUser) {
            this.authService = authService;
            this.currentUser = currentUser;
        }

        @PostMapping("/register")
        public ResponseEntity<Dtos.AuthResponse> register(@Valid @RequestBody Dtos.RegisterRequest request) {
            return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
        }

        @PostMapping("/login")
        public Dtos.AuthResponse login(@Valid @RequestBody Dtos.LoginRequest request) {
            return authService.login(request);
        }

        @GetMapping("/me")
        public Dtos.UserResponse me() {
            return authService.userResponse(currentUser.currentUser());
        }

        /** Edit my profile (name, contact, department, vehicle). JWT required. */
        @PutMapping("/me")
        public Dtos.UserResponse updateMe(@Valid @RequestBody Dtos.UpdateProfileRequest request) {
            return authService.updateProfile(currentUser.currentUser(), request);
        }
    }

    /** Public liveness probe so the UI can honestly show Live vs Demo mode. */
    @RestController
    @RequestMapping("/api/health")
    public static class HealthController {
        @GetMapping
        public Map<String, String> health() {
            return Map.of("status", "UP", "app", "CampusPark EV backend");
        }
    }

    @RestController
    @RequestMapping("/api/parking")
    public static class ParkingController {
        private final ParkingZoneRepository zones;
        private final RecommendationService recommendations;
        private final AvailabilityEventService availabilityEvents;
        private final PredictionService predictions;
        private final CurrentUserService currentUser;

        public ParkingController(ParkingZoneRepository zones, RecommendationService recommendations,
                                 AvailabilityEventService availabilityEvents,
                                 PredictionService predictions,
                                 CurrentUserService currentUser) {
            this.zones = zones;
            this.recommendations = recommendations;
            this.availabilityEvents = availabilityEvents;
            this.predictions = predictions;
            this.currentUser = currentUser;
        }

        /** Live availability: every zone with its slot grid. */
        @GetMapping("/zones")
        @Transactional(readOnly = true)
        public List<Dtos.ZoneResponse> zones() {
            return zones.findAllByOrderByIdAsc().stream().map(Dtos.ZoneResponse::from).toList();
        }

        /**
         * Smart recommendation: the best free slot for the logged-in user,
         * scored from live availability, distance, price, a free charger in
         * the zone, and the user's saved vehicle (fuel + category).
         */
        /**
         * Real-time availability stream (Server-Sent Events, JWT required).
         * The browser keeps this open; every booking / check-in / check-out /
         * cancel pushes an "availability-changed" event so all open windows
         * refresh their slot grid immediately, without reloading the page.
         */
        @GetMapping(value = "/availability/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        public SseEmitter availabilityStream() {
            currentUser.currentUser(); // only logged-in users may watch the grid
            return availabilityEvents.subscribe();
        }

        @GetMapping("/recommendation")
        public Dtos.RecommendationResponse recommendation() {
            return recommendations.recommend(currentUser.currentUser());
        }

        /**
         * Next-hour availability prediction per zone: live occupancy plus a
         * time-of-day peak factor (free now + expected departures -
         * expected arrivals), with trend, confidence and a plain reason.
         */
        @GetMapping("/prediction")
        public Dtos.PredictionResponse prediction() {
            currentUser.currentUser(); // logged-in users only, like the rest of the API
            return predictions.predict();
        }
    }

    /** Green Points: my level/rank, CO2 saved estimate and the leaderboard. */
    @RestController
    @RequestMapping("/api/green")
    public static class GreenController {
        private final GreenPointsService greenPoints;
        private final CurrentUserService currentUser;

        public GreenController(GreenPointsService greenPoints, CurrentUserService currentUser) {
            this.greenPoints = greenPoints;
            this.currentUser = currentUser;
        }

        @GetMapping("/summary")
        public Dtos.GreenSummary summary() {
            return greenPoints.summary(currentUser.currentUser());
        }
    }

    @RestController
    @RequestMapping("/api/chargers")
    public static class ChargerController {
        private final EvChargerRepository chargers;
        private final ChargerFaultService faultService;
        private final CurrentUserService currentUser;

        public ChargerController(EvChargerRepository chargers, ChargerFaultService faultService,
                                 CurrentUserService currentUser) {
            this.chargers = chargers;
            this.faultService = faultService;
            this.currentUser = currentUser;
        }

        @GetMapping
        @Transactional(readOnly = true)
        public List<Dtos.ChargerResponse> chargers() {
            return chargers.findAllByOrderByIdAsc().stream().map(Dtos.ChargerResponse::from).toList();
        }

        /** Report a charger fault; an idle charger goes to MAINTENANCE. */
        @PostMapping("/{code}/fault-reports")
        @Transactional
        public ResponseEntity<Dtos.FaultReportResponse> reportFault(
                @PathVariable("code") String code,
                @Valid @RequestBody Dtos.CreateFaultReportRequest request) {
            return ResponseEntity.status(HttpStatus.CREATED).body(Dtos.FaultReportResponse.from(
                    faultService.report(currentUser.currentUser(), code, request)));
        }

        @GetMapping("/fault-reports/my")
        @Transactional(readOnly = true)
        public List<Dtos.FaultReportResponse> myFaultReports() {
            return faultService.myReports(currentUser.currentUser()).stream()
                    .map(Dtos.FaultReportResponse::from).toList();
        }
    }

    @RestController
    @RequestMapping("/api/bookings")
    public static class BookingController {
        private final BookingService bookingService;
        private final CurrentUserService currentUser;

        public BookingController(BookingService bookingService, CurrentUserService currentUser) {
            this.bookingService = bookingService;
            this.currentUser = currentUser;
        }

        @PostMapping
        @Transactional
        public ResponseEntity<Dtos.BookingResponse> create(@Valid @RequestBody Dtos.CreateBookingRequest request) {
            AppUser user = currentUser.currentUser();
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Dtos.BookingResponse.from(bookingService.create(user, request)));
        }

        @GetMapping("/my")
        @Transactional(readOnly = true)
        public List<Dtos.BookingResponse> myBookings() {
            return bookingService.myBookings(currentUser.currentUser()).stream()
                    .map(Dtos.BookingResponse::from).toList();
        }

        @PostMapping("/{id}/check-in")
        @Transactional
        public Dtos.BookingResponse checkIn(@PathVariable("id") Long id) {
            return Dtos.BookingResponse.from(bookingService.checkIn(currentUser.currentUser(), id));
        }

        @PostMapping("/{id}/check-out")
        @Transactional
        public Dtos.BookingResponse checkOut(@PathVariable("id") Long id) {
            return Dtos.BookingResponse.from(bookingService.checkOut(currentUser.currentUser(), id));
        }

        @PostMapping("/{id}/cancel")
        @Transactional
        public Dtos.BookingResponse cancel(@PathVariable("id") Long id) {
            return Dtos.BookingResponse.from(bookingService.cancel(currentUser.currentUser(), id));
        }
    }

    /** EV charging sessions: estimate, my sessions, start and stop. */
    /** Slot waitlist: join a booked slot's queue, see my queue spots, leave. */
    @RestController
    @RequestMapping("/api/waitlist")
    public static class WaitlistController {
        private final WaitlistService waitlistService;
        private final CurrentUserService currentUser;

        public WaitlistController(WaitlistService waitlistService, CurrentUserService currentUser) {
            this.waitlistService = waitlistService;
            this.currentUser = currentUser;
        }

        @PostMapping("/{slotCode}")
        @Transactional
        public ResponseEntity<Dtos.WaitlistEntryResponse> join(@PathVariable("slotCode") String slotCode) {
            var entry = waitlistService.join(currentUser.currentUser(), slotCode);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Dtos.WaitlistEntryResponse.from(entry, waitlistService.positionOf(entry)));
        }

        @GetMapping("/my")
        @Transactional(readOnly = true)
        public List<Dtos.WaitlistEntryResponse> myEntries() {
            return waitlistService.myEntries(currentUser.currentUser()).stream()
                    .map(e -> Dtos.WaitlistEntryResponse.from(e, waitlistService.positionOf(e)))
                    .toList();
        }

        @PostMapping("/{id}/leave")
        @Transactional
        public Dtos.WaitlistEntryResponse leave(@PathVariable("id") Long id) {
            var entry = waitlistService.leave(currentUser.currentUser(), id);
            return Dtos.WaitlistEntryResponse.from(entry, 0);
        }
    }

    @RestController
    @RequestMapping("/api/charging")
    public static class ChargingController {
        private final ChargingService chargingService;
        private final CurrentUserService currentUser;

        public ChargingController(ChargingService chargingService, CurrentUserService currentUser) {
            this.chargingService = chargingService;
            this.currentUser = currentUser;
        }

        /** Estimated kWh and cost before booking, e.g. ?chargerCode=EV-A1&minutes=120. */
        @GetMapping("/estimate")
        public Dtos.ChargingEstimateResponse estimate(@RequestParam("chargerCode") String chargerCode,
                                                      @RequestParam("minutes") int minutes) {
            currentUser.currentUser(); // logged-in users only, like the rest of the API
            return chargingService.estimate(chargerCode, minutes);
        }

        @GetMapping("/my")
        @Transactional(readOnly = true)
        public List<Dtos.ChargingSessionResponse> mySessions() {
            return chargingService.mySessions(currentUser.currentUser()).stream()
                    .map(Dtos.ChargingSessionResponse::from).toList();
        }

        @PostMapping("/{bookingId}/start")
        @Transactional
        public Dtos.ChargingSessionResponse start(@PathVariable("bookingId") Long bookingId) {
            return Dtos.ChargingSessionResponse.from(
                    chargingService.start(currentUser.currentUser(), bookingId));
        }

        @PostMapping("/{bookingId}/stop")
        @Transactional
        public Dtos.ChargingSessionResponse stop(@PathVariable("bookingId") Long bookingId) {
            return Dtos.ChargingSessionResponse.from(
                    chargingService.stop(currentUser.currentUser(), bookingId));
        }
    }

    @RestController
    @RequestMapping("/api/payments")
    public static class PaymentController {
        private final PaymentService paymentService;
        private final CurrentUserService currentUser;

        public PaymentController(PaymentService paymentService, CurrentUserService currentUser) {
            this.paymentService = paymentService;
            this.currentUser = currentUser;
        }

        @PostMapping
        @Transactional
        public ResponseEntity<Dtos.PaymentResponse> pay(@Valid @RequestBody Dtos.CreatePaymentRequest request) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Dtos.PaymentResponse.from(paymentService.pay(currentUser.currentUser(), request)));
        }

        @GetMapping("/my")
        @Transactional(readOnly = true)
        public List<Dtos.PaymentResponse> myPayments() {
            return paymentService.myPayments(currentUser.currentUser()).stream()
                    .map(Dtos.PaymentResponse::from).toList();
        }
    }

    @RestController
    @RequestMapping("/api/notifications")
    public static class NotificationController {
        private final NotificationService notificationService;
        private final CurrentUserService currentUser;

        public NotificationController(NotificationService notificationService, CurrentUserService currentUser) {
            this.notificationService = notificationService;
            this.currentUser = currentUser;
        }

        @GetMapping("/my")
        @Transactional(readOnly = true)
        public List<Dtos.NotificationResponse> myNotifications() {
            return notificationService.forUser(currentUser.currentUser()).stream()
                    .map(Dtos.NotificationResponse::from).toList();
        }

        @PostMapping("/read-all")
        public ResponseEntity<Void> markAllRead() {
            notificationService.markAllRead(currentUser.currentUser());
            return ResponseEntity.noContent().build();
        }
    }

    @RestController
    @RequestMapping("/api/admin")
    public static class AdminController {
        private final AdminService adminService;
        private final ChargerFaultService faultService;
        private final CurrentUserService currentUser;

        public AdminController(AdminService adminService, ChargerFaultService faultService,
                               CurrentUserService currentUser) {
            this.adminService = adminService;
            this.faultService = faultService;
            this.currentUser = currentUser;
        }

        @GetMapping("/summary")
        public Dtos.AdminSummary summary() {
            return adminService.summary();
        }

        /** All charger fault reports, newest first (ADMIN role only). */
        @GetMapping("/fault-reports")
        @Transactional(readOnly = true)
        public List<Dtos.FaultReportResponse> faultReports() {
            return faultService.allReports().stream().map(Dtos.FaultReportResponse::from).toList();
        }

        /** Resolve a fault; last open report frees the charger. */
        @PostMapping("/fault-reports/{id}/resolve")
        @Transactional
        public Dtos.FaultReportResponse resolveFault(@PathVariable("id") Long id,
                @RequestBody(required = false) Dtos.ResolveFaultReportRequest request) {
            return Dtos.FaultReportResponse.from(
                    faultService.resolve(currentUser.currentUser(), id, request));
        }
    }
}
