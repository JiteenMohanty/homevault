package com.hddcloud.backend.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Simple in-memory lockout: 5 failed attempts for a username locks it for 15 minutes,
 * including attempts with the correct password during the lockout window. Keyed by username
 * rather than client address - this is a single-user app, so there's only one account to
 * protect, and IP-keying is trivially bypassed by rotating source addresses anyway.
 */
@Component
public class LoginRateLimiter {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final Clock clock;
    private final Map<String, AttemptRecord> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public void checkNotLocked(String username) {
        AttemptRecord record = attempts.get(username);
        if (record != null && record.isLocked(clock.instant())) {
            throw new AuthenticationFailedException();
        }
    }

    public void recordFailure(String username) {
        attempts.compute(username, (key, existing) -> {
            Instant now = clock.instant();
            int previousCount = (existing == null || existing.hasExpiredLock(now)) ? 0 : existing.count();
            int count = previousCount + 1;
            Instant lockedUntil = count >= MAX_ATTEMPTS ? now.plus(LOCK_DURATION) : null;
            return new AttemptRecord(count, lockedUntil);
        });
    }

    public void recordSuccess(String username) {
        attempts.remove(username);
    }

    private record AttemptRecord(int count, Instant lockedUntil) {

        boolean isLocked(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }

        boolean hasExpiredLock(Instant now) {
            return lockedUntil != null && !now.isBefore(lockedUntil);
        }
    }
}
