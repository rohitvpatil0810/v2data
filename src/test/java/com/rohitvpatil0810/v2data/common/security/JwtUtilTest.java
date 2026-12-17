package com.rohitvpatil0810.v2data.common.security;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadTokenException;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUtilTest {

    private JwtUtil jwtUtil;
    private User user;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "accessTokenSecret", "test-access-secret-at-least-32-chars");
        ReflectionTestUtils.setField(jwtUtil, "refreshTokenSecret", "test-refresh-secret-at-least-32-chars");
        user = User.builder().email("user@example.com").build();
    }

    @Test
    void liveTicketCarriesLiveTypeSubjectAndTwoMinuteExpiry() throws Exception {
        String ticket = jwtUtil.generateLiveTicket(user);

        Claims claims = jwtUtil.verifyLiveTicket(ticket);

        assertEquals("user@example.com", claims.getSubject());
        assertEquals("live", claims.get("token_type", String.class));
        assertEquals(120_000, claims.getExpiration().getTime() - claims.getIssuedAt().getTime());
    }

    @Test
    void accessTokenCannotBeUsedAsLiveTicket() {
        String accessToken = jwtUtil.generateAccessToken(user);

        assertThrows(BadTokenException.class, () -> jwtUtil.verifyLiveTicket(accessToken));
    }

    @Test
    void liveTicketCannotBeUsedAsAccessToken() {
        String ticket = jwtUtil.generateLiveTicket(user);

        assertThrows(BadTokenException.class, () -> jwtUtil.verifyAccessToken(ticket));
    }
}
