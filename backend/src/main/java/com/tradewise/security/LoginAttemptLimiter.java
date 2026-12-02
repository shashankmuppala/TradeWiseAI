package com.tradewise.security;

import com.tradewise.common.ClockPort;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Blocks a username after too many failed logins within a sliding window. */
@Component
class LoginAttemptLimiter {

    private static final int MAX_TRACKED_USERNAMES = 10_000;

    private final ClockPort clock;
    private final int maxFailures;
    private final Duration window;
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    LoginAttemptLimiter(ClockPort clock, SecurityProperties properties) {
        this.clock = clock;
        this.maxFailures = properties.login().maxFailures();
        this.window = properties.login().window();
    }

    /** Returns how long the caller must wait, or empty when an attempt is allowed. */
    Optional<Duration> retryAfter(String username) {
        Deque<Instant> attempts = failures.get(key(username));
        if (attempts == null) {
            return Optional.empty();
        }
        synchronized (attempts) {
            Instant now = clock.now();
            prune(attempts, now);
            if (attempts.size() < maxFailures) {
                return Optional.empty();
            }
            return Optional.of(Duration.between(now, attempts.peekFirst().plus(window)));
        }
    }

    void recordFailure(String username) {
        if (failures.size() >= MAX_TRACKED_USERNAMES) {
            evictExpired();
        }
        Deque<Instant> attempts = failures.computeIfAbsent(key(username), k -> new ArrayDeque<>());
        synchronized (attempts) {
            Instant now = clock.now();
            prune(attempts, now);
            attempts.addLast(now);
        }
    }

    void recordSuccess(String username) {
        failures.remove(key(username));
    }

    private void prune(Deque<Instant> attempts, Instant now) {
        Instant cutoff = now.minus(window);
        while (!attempts.isEmpty() && !attempts.peekFirst().isAfter(cutoff)) {
            attempts.removeFirst();
        }
    }

    private void evictExpired() {
        Instant now = clock.now();
        failures.values().forEach(attempts -> {
            synchronized (attempts) {
                prune(attempts, now);
            }
        });
        failures.values().removeIf(Deque::isEmpty);
    }

    private static String key(String username) {
        return username.strip().toLowerCase(Locale.ROOT);
    }
}
