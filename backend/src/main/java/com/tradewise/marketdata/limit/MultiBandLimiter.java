package com.tradewise.marketdata.limit;

import com.tradewise.common.ClockPort;
import com.tradewise.marketdata.RateBand;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import java.time.Instant;
import java.util.List;

/**
 * All bands apply at once: a request needs a token from every band. Backed by Bucket4j, clocked by
 * {@link ClockPort} so tests and any future simulation can move time explicitly.
 */
public final class MultiBandLimiter {

    private final Bucket bucket;

    public MultiBandLimiter(List<RateBand> bands, ClockPort clock) {
        if (bands.isEmpty()) {
            throw new IllegalArgumentException("At least one rate band is required");
        }
        var builder = Bucket.builder();
        for (RateBand band : bands) {
            builder.addLimit(Bandwidth.builder()
                    .capacity(band.permits())
                    .refillIntervally(band.permits(), band.period())
                    .build());
        }
        this.bucket = builder.withCustomTimePrecision(timeMeter(clock)).build();
    }

    /** False when any band is exhausted. Never blocks. */
    public boolean tryAcquire() {
        return bucket.tryConsume(1);
    }

    private static TimeMeter timeMeter(ClockPort clock) {
        return new TimeMeter() {
            @Override
            public long currentTimeNanos() {
                Instant now = clock.now();
                return Math.addExact(Math.multiplyExact(now.getEpochSecond(), 1_000_000_000L), now.getNano());
            }

            @Override
            public boolean isWallClockBased() {
                return false;
            }
        };
    }
}
