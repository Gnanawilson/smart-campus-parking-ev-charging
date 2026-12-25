package com.campus.smartparking;

import com.campus.smartparking.entity.Booking;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.entity.EvCharger;
import com.campus.smartparking.service.ChargingService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * EV charging maths: the estimate shown before booking, the booking amount
 * and the final bill must all use the same model
 * (power x hours x 0.8 utilisation, capped at 40 kWh).
 */
class ChargingServiceTests {

    @Test
    void estimateUsesPowerHoursAndUtilisation() {
        // 22 kW for 2 hours: 22 x 2 x 0.8 = 35.20 kWh.
        assertEquals(new BigDecimal("35.20"), ChargingService.estimateKwh(22, 120));
        // 11 kW for 30 minutes: 11 x 0.5 x 0.8 = 4.40 kWh.
        assertEquals(new BigDecimal("4.40"), ChargingService.estimateKwh(11, 30));
    }

    @Test
    void estimateIsCappedAtFortyKwh() {
        // 60 kW fast charger for 4 hours would be 192 kWh uncapped.
        assertEquals(new BigDecimal("40.00"), ChargingService.estimateKwh(60, 240));
    }

    @Test
    void costIsKwhTimesPricePerKwh() {
        assertEquals(new BigDecimal("528.00"),
                ChargingService.costFor(new BigDecimal("35.20"), new BigDecimal("15")));
    }

    @Test
    void stoppingEarlyBillsOnlyEnergyDelivered() {
        EvCharger charger = new EvCharger();
        charger.setCode("EV-A2");
        charger.setPowerKw(22);
        charger.setPricePerKwh(new BigDecimal("15"));

        Booking booking = new Booking();
        booking.setAmount(new BigDecimal("528.00")); // 2-hour estimate

        ChargingSession session = new ChargingSession();
        session.setCharger(charger);
        session.setStatus(Enums.ChargingStatus.CHARGING);
        session.setEnergyKwh(new BigDecimal("35.20"));
        session.setCost(new BigDecimal("528.00"));
        LocalDateTime start = LocalDateTime.of(2026, 12, 25, 11, 0);
        session.setStartedAt(start);

        // Stop after 30 minutes: 22 x 0.5 x 0.8 = 8.80 kWh, Rs.132.
        ChargingService.finish(session, booking, start.plusMinutes(30));

        assertEquals(Enums.ChargingStatus.COMPLETED, session.getStatus());
        assertEquals(new BigDecimal("8.80"), session.getEnergyKwh());
        assertEquals(new BigDecimal("132.00"), session.getCost());
        assertEquals(new BigDecimal("132.00"), booking.getAmount());
    }

    @Test
    void cancellingBeforeStartRemovesEstimatedCost() {
        EvCharger charger = new EvCharger();
        charger.setCode("EV-A1");
        charger.setPowerKw(60);
        charger.setPricePerKwh(new BigDecimal("18"));

        Booking booking = new Booking();
        // Park + Charge bundle: Rs.80 parking + Rs.720 charging estimate.
        booking.setAmount(new BigDecimal("800.00"));

        ChargingSession session = new ChargingSession();
        session.setCharger(charger);
        session.setStatus(Enums.ChargingStatus.SCHEDULED);
        session.setEnergyKwh(new BigDecimal("40.00"));
        session.setCost(new BigDecimal("720.00"));

        ChargingService.finish(session, booking, LocalDateTime.of(2026, 12, 25, 12, 0));

        assertEquals(Enums.ChargingStatus.CANCELLED, session.getStatus());
        assertEquals(new BigDecimal("80.00"), booking.getAmount());
    }
}
