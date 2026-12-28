package com.campus.smartparking.service;

import com.campus.smartparking.dto.Dtos;
import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.ChargingSession;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.repository.ChargingSessionRepository;
import com.campus.smartparking.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Green Points summary for the logged-in user: points, level, campus rank,
 * leaderboard, and an honest CO2-saved estimate.
 *
 * <p>CO2 estimate: energy from the user's COMPLETED charging sessions
 * multiplied by 0.55 kg CO2 per kWh — roughly the petrol emissions avoided
 * by driving that energy electrically instead of in a petrol car, after
 * allowing for grid electricity emissions. It is an estimate and is
 * labelled as one in the UI; it is never presented as a measured value.
 */
@Service
public class GreenPointsService {

    static final BigDecimal CO2_KG_PER_KWH = new BigDecimal("0.55");

    private final UserRepository users;
    private final ChargingSessionRepository chargingSessions;

    public GreenPointsService(UserRepository users, ChargingSessionRepository chargingSessions) {
        this.users = users;
        this.chargingSessions = chargingSessions;
    }

    @Transactional(readOnly = true)
    public Dtos.GreenSummary summary(AppUser me) {
        // Leaderboard covers students and staff; the admin account is not ranked.
        List<AppUser> ranked = users.findByRoleInOrderByGreenPointsDescIdAsc(
                List.of(Enums.Role.STUDENT, Enums.Role.STAFF));
        int rank = 0;
        for (int i = 0; i < ranked.size(); i++) {
            if (ranked.get(i).getId().equals(me.getId())) {
                rank = i + 1;
                break;
            }
        }
        List<Dtos.LeaderboardEntry> leaderboard = ranked.stream().limit(5)
                .map(u -> new Dtos.LeaderboardEntry(u.getFullName(), u.getCampusId(),
                        u.getGreenPoints(), u.getId().equals(me.getId())))
                .toList();

        BigDecimal energyKwh = chargingSessions.findByUserOrderByIdDesc(me).stream()
                .filter(s -> s.getStatus() == Enums.ChargingStatus.COMPLETED)
                .map(ChargingSession::getEnergyKwh)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal co2SavedKg = energyKwh.multiply(CO2_KG_PER_KWH).setScale(1, RoundingMode.HALF_UP);

        int points = me.getGreenPoints();
        return new Dtos.GreenSummary(points, levelFor(points), nextLevelAt(points),
                Math.max(0, nextLevelAt(points) - points), rank, ranked.size(),
                energyKwh, co2SavedKg, leaderboard);
    }

    /** Level bands: Seed &lt;100, Bronze &lt;250, Silver &lt;500, Gold &lt;800, Platinum 800+. */
    static String levelFor(int points) {
        if (points >= 800) return "Platinum";
        if (points >= 500) return "Gold";
        if (points >= 250) return "Silver";
        if (points >= 100) return "Bronze";
        return "Seed";
    }

    /** Points needed to reach the next level (equal to points at Platinum). */
    static int nextLevelAt(int points) {
        if (points >= 800) return points;
        if (points >= 500) return 800;
        if (points >= 250) return 500;
        if (points >= 100) return 250;
        return 100;
    }
}
