package com.tradewise.marketdata;

import com.tradewise.common.Interval;
import java.time.Instant;
import java.util.Objects;

/** Half-open range {@code [from, to)} of bar open times. */
public record CandleRequest(ProviderInstrumentRef instrument, Interval interval, Instant from, Instant to) {

    public CandleRequest {
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to: " + from + " >= " + to);
        }
    }
}
