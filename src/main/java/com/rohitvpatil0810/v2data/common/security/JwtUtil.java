package com.rohitvpatil0810.v2data.common.security;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadTokenException;
import com.rohitvpatil0810.v2data.common.api.exceptions.TokenExpiredException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Component
@Slf4j
public class JwtUtil {

    private final long accessTokenValidity = 15 * 60; // 15 min
    private final long refreshTokenValidity = 7 * 24 * 60 * 60; // 7 days
    private final long liveTicketValidity = 120; // 2 min, only to open the live recording socket

    @Value("${jwt.secret.access}")
    private String accessTokenSecret;
    @Value("${jwt.secret.refresh}")
    private String refreshTokenSecret;

    private Claims validateToken(String token, String secretKey) {
        return Jwts.parser()
                .verifyWith(generateKey(secretKey))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public Claims verifyRefreshToken(String refreshToken) throws TokenExpiredException, BadTokenException {
        try {
            return validateToken(refreshToken, refreshTokenSecret);
        } catch (ExpiredJwtException ex) {
            throw new TokenExpiredException("Refresh token expired.");
        } catch (JwtException ex) {
            throw new BadTokenException("Invalid refresh token");
        }
    }

    public Claims verifyAccessToken(String accessToken) throws TokenExpiredException, BadTokenException {
        try {
            return validateToken(accessToken, accessTokenSecret);
        } catch (ExpiredJwtException ex) {
            throw new TokenExpiredException("Access token expired.");
        } catch (JwtException ex) {
            throw new BadTokenException("Invalid access token");
        }
    }

    /**
     * Short-lived ticket for opening the live recording WebSocket. Browsers
     * cannot set Authorization headers on WebSocket handshakes, so the
     * client first exchanges its access token for this ticket. It is signed
     * with the refresh secret (not the access secret) so it can never be
     * used as a regular API access token, and it carries token_type=live.
     */
    public String generateLiveTicket(UserDetails userDetails) {
        return generateToken(userDetails, refreshTokenSecret, "live", liveTicketValidity);
    }

    public Claims verifyLiveTicket(String ticket) throws TokenExpiredException, BadTokenException {
        try {
            Claims claims = validateToken(ticket, refreshTokenSecret);
            if (!"live".equals(claims.get("token_type", String.class))) {
                throw new BadTokenException("Invalid live ticket");
            }
            return claims;
        } catch (ExpiredJwtException ex) {
            throw new TokenExpiredException("Live ticket expired.");
        } catch (BadTokenException ex) {
            throw ex;
        } catch (JwtException ex) {
            throw new BadTokenException("Invalid live ticket");
        }
    }

    public String generateAccessToken(UserDetails userDetails) {
        return generateToken(userDetails, accessTokenSecret, "access", accessTokenValidity);
    }

    public String generateRefreshToken(UserDetails userDetails) {
        return generateToken(userDetails, refreshTokenSecret, "refresh", refreshTokenValidity);
    }

    private String generateToken(UserDetails userDetails, String secret, String tokenType, long validitySeconds) {
        return Jwts.builder()
                .subject(userDetails.getUsername())
                .claim("token_type", tokenType)
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(validitySeconds)))
                .signWith(generateKey(secret))
                .compact();
    }

    private SecretKey generateKey(String secret) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
