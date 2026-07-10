package com.hddcloud.backend.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final LoginRateLimiter rateLimiter = new LoginRateLimiter(clock);

    @Test
    void allowsAttempts_belowTheThreshold() {
        for (int i = 0; i < 4; i++) {
            assertThatCode(() -> rateLimiter.checkNotLocked("admin")).doesNotThrowAnyException();
            rateLimiter.recordFailure("admin");
        }
        assertThatCode(() -> rateLimiter.checkNotLocked("admin")).doesNotThrowAnyException();
    }

    @Test
    void locksAfterFiveFailures() {
        for (int i = 0; i < 5; i++) {
            rateLimiter.recordFailure("admin");
        }

        assertThatThrownBy(() -> rateLimiter.checkNotLocked("admin"))
                .isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void successResetsTheCounter() {
        for (int i = 0; i < 4; i++) {
            rateLimiter.recordFailure("admin");
        }
        rateLimiter.recordSuccess("admin");

        for (int i = 0; i < 4; i++) {
            rateLimiter.recordFailure("admin");
        }

        assertThatCode(() -> rateLimiter.checkNotLocked("admin")).doesNotThrowAnyException();
    }

    @Test
    void lockExpiresAfter15Minutes_andCounterResetsFresh() {
        for (int i = 0; i < 5; i++) {
            rateLimiter.recordFailure("admin");
        }
        assertThatThrownBy(() -> rateLimiter.checkNotLocked("admin")).isInstanceOf(AuthenticationFailedException.class);

        clock.advance(Duration.ofMinutes(15).plusSeconds(1));

        assertThatCode(() -> rateLimiter.checkNotLocked("admin")).doesNotThrowAnyException();

        // fresh count after expiry - four more failures should NOT re-lock
        for (int i = 0; i < 4; i++) {
            rateLimiter.recordFailure("admin");
        }
        assertThatCode(() -> rateLimiter.checkNotLocked("admin")).doesNotThrowAnyException();
    }

    @Test
    void lockoutIsPerUsername() {
        for (int i = 0; i < 5; i++) {
            rateLimiter.recordFailure("admin");
        }

        assertThatCode(() -> rateLimiter.checkNotLocked("someone-else")).doesNotThrowAnyException();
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
