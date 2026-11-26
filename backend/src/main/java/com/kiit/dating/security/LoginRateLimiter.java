package com.kiit.dating.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LoginRateLimiter {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION_SECONDS = 15 * 60; // 15 minutes

    private static class Attempt {
        int count;
        Instant lockedUntil;
        Instant lastAttempt;

        Attempt(int count, Instant lockedUntil, Instant lastAttempt) {
            this.count = count;
            this.lockedUntil = lockedUntil;
            this.lastAttempt = lastAttempt;
        }
    }

    private final ConcurrentHashMap<String, Attempt> attempts = new ConcurrentHashMap<>();

    public boolean isLocked(String key) {
        String normalized = normalizeKey(key);
        Attempt attempt = attempts.get(normalized);
        if (attempt == null) return false;

        if (attempt.lockedUntil != null) {
            if (Instant.now().isBefore(attempt.lockedUntil)) {
                return true;
            } else {
                // Lockout expired, reset
                attempts.remove(normalized);
                return false;
            }
        }
        return false;
    }

    public void recordFailure(String key) {
        String normalized = normalizeKey(key);
        attempts.compute(normalized, (k, attempt) -> {
            Instant now = Instant.now();
            if (attempt == null) {
                return new Attempt(1, null, now);
            }
            // If already locked and expired, start fresh
            if (attempt.lockedUntil != null && now.isAfter(attempt.lockedUntil)) {
                return new Attempt(1, null, now);
            }
            int newCount = attempt.count + 1;
            Instant lockedUntil = (newCount >= MAX_FAILED_ATTEMPTS)
                    ? now.plusSeconds(LOCKOUT_DURATION_SECONDS)
                    : null;
            return new Attempt(newCount, lockedUntil, now);
        });
    }

    public void recordSuccess(String key) {
        attempts.remove(normalizeKey(key));
    }

    public int getRemainingAttempts(String key) {
        Attempt attempt = attempts.get(normalizeKey(key));
        if (attempt == null) return MAX_FAILED_ATTEMPTS;
        return Math.max(0, MAX_FAILED_ATTEMPTS - attempt.count);
    }

    public long getRemainingLockoutMinutes(String key) {
        Attempt attempt = attempts.get(normalizeKey(key));
        if (attempt == null || attempt.lockedUntil == null) return 0;
        long secondsLeft = attempt.lockedUntil.getEpochSecond() - Instant.now().getEpochSecond();
        return Math.max(1, (secondsLeft + 59) / 60);
    }

    private String normalizeKey(String key) {
        return key != null ? key.trim().toLowerCase() : "";
    }
}
