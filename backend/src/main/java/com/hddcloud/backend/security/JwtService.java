package com.hddcloud.backend.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * Issues and validates HS256 JWTs for the single configured user. The signing key is derived
 * from {@code security.jwt-secret} at construction time - a missing or too-short secret fails
 * fast here (via {@link Keys#hmacShaKeyFor}) rather than allowing the app to run with broken
 * auth.
 */
@Component
public class JwtService {

    private static final Duration EXPIRY = Duration.ofHours(24);

    private final SecretKey key;
    private final Clock clock;

    public JwtService(SecurityProperties properties, Clock clock) {
        this.key = Keys.hmacShaKeyFor(properties.jwtSecret().getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public String generateToken(String username) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(username)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(EXPIRY)))
                .signWith(key)
                .compact();
    }

    /** @throws JwtException if the token is malformed, tampered with, or expired. */
    public String validateAndGetSubject(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload()
                .getSubject();
    }
}
