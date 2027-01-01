package com.campus.smartparking;

import com.campus.smartparking.entity.AppUser;
import com.campus.smartparking.entity.Enums;
import com.campus.smartparking.security.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT security: a login token must carry the user's campus ID and role,
 * must be rejected if it was signed with a different secret (tampering),
 * and must be rejected once it has expired.
 */
class JwtUtilTests {

    // Test-only secrets (HS256 needs at least 256 bits). Never used in the app.
    private static final String TEST_SECRET =
            "test-only-secret-for-jwt-unit-tests-0123456789abcdef";
    private static final String OTHER_SECRET =
            "a-completely-different-test-secret-9876543210fedcba";

    private AppUser student() {
        AppUser user = new AppUser();
        user.setCampusId("STU-2026-001");
        user.setFullName("Wilson");
        user.setRole(Enums.Role.STUDENT);
        return user;
    }

    @Test
    void tokenCarriesCampusIdRoleAndNameClaims() {
        JwtUtil jwt = new JwtUtil(TEST_SECRET, 60_000);

        Claims claims = jwt.parse(jwt.generateToken(student()));

        assertEquals("STU-2026-001", claims.getSubject());
        assertEquals("STUDENT", claims.get("role", String.class));
        assertEquals("Wilson", claims.get("name", String.class));
        assertTrue(claims.getExpiration().after(claims.getIssuedAt()));
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String token = new JwtUtil(OTHER_SECRET, 60_000).generateToken(student());

        JwtUtil jwt = new JwtUtil(TEST_SECRET, 60_000);

        assertThrows(JwtException.class, () -> jwt.parse(token));
    }

    @Test
    void expiredTokenIsRejected() {
        // Negative lifetime = the token is already expired when issued.
        JwtUtil jwt = new JwtUtil(TEST_SECRET, -60_000);
        String token = jwt.generateToken(student());

        assertThrows(ExpiredJwtException.class, () -> jwt.parse(token));
    }
}
