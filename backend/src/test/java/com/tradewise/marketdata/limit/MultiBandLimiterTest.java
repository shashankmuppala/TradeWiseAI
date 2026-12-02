package com.tradewise.marketdata.limit;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.common.ClockPort;
import com.tradewise.marketdata.RateBand;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class MultiBandLimiterTest {

    @Test
    void everyBandAppliesAndRefillsWhenTheClockAdvances() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-02T04:00:00Z"));
        MultiBandLimiter limiter = new MultiBandLimiter(
                List.of(RateBand.perSecond(5), new RateBand(2, Duration.ofMinutes(1))), clock);

        assertThat(limiter.tryAcquire()).isTrue();
        assertThat(limiter.tryAcquire()).isTrue();
        assertThat(limiter.tryAcquire()).isFalse();

        clock.advance(Duration.ofMinutes(1));
        assertThat(limiter.tryAcquire()).isTrue();
    }

    private static final class MutableClock implements ClockPort {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant now() {
            return now;
        }
    }
}
