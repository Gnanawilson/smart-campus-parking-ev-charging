package com.campus.smartparking;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.UserRepository;
import com.campus.smartparking.service.GreenPointsService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Green Points: level bands, campus rank, leaderboard, CO2 estimate. */
class GreenPointsServiceTests {

    private AppUser user(long id, String campusId, String name, int points) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setCampusId(campusId);
        user.setFullName(name);
        user.setRole(Enums.Role.fromCampusId(campusId));
        user.setGreenPoints(points);
        return user;
    }

    private ChargingSession session(String kwh, Enums.ChargingStatus status) {
        ChargingSession session = new ChargingSession();
        session.setEnergyKwh(new BigDecimal(kwh));
        session.setStatus(status);
        return session;
    }

    @Test
    void summaryGivesLevelRankLeaderboardAndCo2Estimate() {
        AppUser wilson = user(1L, "STU-2026-001", "Wilson", 340);
        AppUser ananya = user(2L, "STU-2026-014", "Ananya R.", 520);
        AppUser priya = user(3L, "STF-2026-001", "Dr. Priya Sharma", 180);

        UserRepository users = mock(UserRepository.class);
        when(users.findByRoleInOrderByGreenPointsDescIdAsc(anyCollection()))
                .thenReturn(List.of(ananya, wilson, priya));
        ChargingSessionRepository sessions = mock(ChargingSessionRepository.class);
        // Only COMPLETED sessions count toward energy / CO2.
        when(sessions.findByUserOrderByIdDesc(wilson)).thenReturn(List.of(
                session("14.40", Enums.ChargingStatus.COMPLETED),
                session("20.00", Enums.ChargingStatus.SCHEDULED),
                session("5.60", Enums.ChargingStatus.COMPLETED)));

        Dtos.GreenSummary summary = new GreenPointsService(users, sessions).summary(wilson);

        assertEquals(340, summary.greenPoints());
        assertEquals("Silver", summary.level());
        assertEquals(500, summary.nextLevelAt());
        assertEquals(160, summary.pointsToNextLevel());
        assertEquals(2, summary.rank());
        assertEquals(3, summary.totalRankedUsers());
        assertEquals(new BigDecimal("20.00"), summary.energyChargedKwh());
        // 20 kWh x 0.55 kg/kWh = 11.0 kg CO2 saved (estimate).
        assertEquals(new BigDecimal("11.0"), summary.co2SavedKg());
        assertEquals(3, summary.leaderboard().size());
        assertEquals("Ananya R.", summary.leaderboard().get(0).name());
        assertTrue(summary.leaderboard().get(1).me());
    }

    @Test
    void levelBandsAndPlatinumCap() {
        UserRepository users = mock(UserRepository.class);
        ChargingSessionRepository sessions = mock(ChargingSessionRepository.class);
        GreenPointsService service = new GreenPointsService(users, sessions);

        AppUser seed = user(9L, "STU-2026-099", "New Student", 40);
        when(users.findByRoleInOrderByGreenPointsDescIdAsc(anyCollection())).thenReturn(List.of(seed));
        when(sessions.findByUserOrderByIdDesc(seed)).thenReturn(List.of());
        Dtos.GreenSummary seedSummary = service.summary(seed);
        assertEquals("Seed", seedSummary.level());
        assertEquals(60, seedSummary.pointsToNextLevel());
        assertEquals(new BigDecimal("0.0"), seedSummary.co2SavedKg());

        AppUser platinum = user(10L, "STF-2026-010", "Top Staff", 900);
        when(users.findByRoleInOrderByGreenPointsDescIdAsc(anyCollection())).thenReturn(List.of(platinum));
        when(sessions.findByUserOrderByIdDesc(platinum)).thenReturn(List.of());
        Dtos.GreenSummary platinumSummary = service.summary(platinum);
        assertEquals("Platinum", platinumSummary.level());
        assertEquals(0, platinumSummary.pointsToNextLevel());
    }
}
