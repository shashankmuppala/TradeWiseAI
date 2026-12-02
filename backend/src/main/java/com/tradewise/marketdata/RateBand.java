package com.tradewise.marketdata;

import java.time.Duration;
import java.util.Objects;

/** At most {@code permits} requests in any rolling {@code period}. */
public record RateBand(int permits, Duration period) {

    public RateBand {
        Objects.requireNonNull(period, "period");
        if (permits < 1) {
            throw new IllegalArgumentException("permits must be >= 1");
        }
        if (period.isZero() || period.isNegative()) {
            throw new IllegalArgumentException("period must be positive");
        }
    }

    public static RateBand perSecond(int permits) {
        return new RateBand(permits, Duration.ofSeconds(1));
    }

    public static RateBand perMinute(int permits) {
        return new RateBand(permits, Duration.ofMinutes(1));
    }

    public static RateBand perHour(int permits) {
        return new RateBand(permits, Duration.ofHours(1));
    }
}
