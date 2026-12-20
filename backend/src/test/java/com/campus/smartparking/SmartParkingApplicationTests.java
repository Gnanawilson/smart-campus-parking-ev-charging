package com.campus.smartparking;

import com.campus.smartparking.entity.Enums;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("dev")
class SmartParkingApplicationTests {

    @Test
    void contextLoads() {
    }

    @Test
    void roleIsDetectedFromCampusIdPrefix() {
        assertEquals(Enums.Role.STUDENT, Enums.Role.fromCampusId("STU-2026-001"));
        assertEquals(Enums.Role.STAFF, Enums.Role.fromCampusId("STF-2026-001"));
        assertEquals(Enums.Role.ADMIN, Enums.Role.fromCampusId("ADM-001"));
        assertThrows(IllegalArgumentException.class, () -> Enums.Role.fromCampusId("XYZ-1"));
    }
}
