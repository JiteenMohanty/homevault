package com.hddcloud.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-key-that-is-at-least-32-bytes-long";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final JwtService jwtService = new JwtService(new SecurityProperties("admin", "", SECRET), clock);

    @Test
    void generatesToken_thatValidatesBackToTheSameUsername() {
        String token = jwtService.generateToken("admin");

        assertThat(jwtService.validateAndGetSubject(token)).isEqualTo("admin");
    }

    @Test
    void rejectsMalformedToken() {
        assertThatThrownBy(() -> jwtService.validateAndGetSubject("not-a-real-token"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenSignedWithDifferentSecret() {
        SecretKey wrongKey = Keys.hmacShaKeyFor("a-completely-different-secret-key-32-bytes!!".getBytes());
        String forged = Jwts.builder()
                .subject("admin")
                .issuedAt(Date.from(clock.instant()))
                .expiration(Date.from(clock.instant().plus(Duration.ofHours(1))))
                .signWith(wrongKey)
                .compact();

        assertThatThrownBy(() -> jwtService.validateAndGetSubject(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredToken() {
        String token = jwtService.generateToken("admin");

        clock.advance(Duration.ofHours(25));

        assertThatThrownBy(() -> jwtService.validateAndGetSubject(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenIsStillValid_justBeforeExpiry() {
        String token = jwtService.generateToken("admin");

        clock.advance(Duration.ofHours(23).plusMinutes(59));

        assertThat(jwtService.validateAndGetSubject(token)).isEqualTo("admin");
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
