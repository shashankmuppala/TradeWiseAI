package com.tradewise.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.common.ClockPort;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class LoginAttemptLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-02T04:00:00Z"));
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock, new SecurityProperties(
            new SecurityProperties.Login(5, Duration.ofMinutes(15)), new SecurityProperties.Bootstrap(null, null), ""));

    @Test
    void allowsAttemptsBelowTheLimit() {
        failTimes("owner", 4);

        assertThat(limiter.retryAfter("owner")).isEmpty();
    }

    @Test
    void blocksAfterFiveFailuresUntilTheOldestLeavesTheWindow() {
        failTimes("owner", 5);

        assertThat(limiter.retryAfter("owner")).contains(Duration.ofMinutes(15));

        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.retryAfter("owner")).contains(Duration.ofMinutes(5));

        clock.advance(Duration.ofMinutes(5));
        assertThat(limiter.retryAfter("owner")).isEmpty();
    }

    @Test
    void usernamesAreCaseInsensitiveAndIndependent() {
        failTimes("Owner", 5);

        assertThat(limiter.retryAfter("OWNER ")).isPresent();
        assertThat(limiter.retryAfter("someone-else")).isEmpty();
    }

    @Test
    void successClearsFailures() {
        failTimes("owner", 4);
        limiter.recordSuccess("owner");
        failTimes("owner", 4);

        assertThat(limiter.retryAfter("owner")).isEmpty();
    }

    private void failTimes(String username, int count) {
        for (int i = 0; i < count; i++) {
            limiter.recordFailure(username);
        }
    }

    private static final class MutableClock implements ClockPort {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant now() {
            return now;
        }
    }
}
