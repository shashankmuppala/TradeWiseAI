package com.tradewise.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A bar exactly as the provider returned it: unadjusted, not gap-filled, not validated beyond nulls.
 * OHLC consistency is the data quality checker's job, so inconsistent bars can still be recorded and reported.
 *
 * @param openTime start of the bar
 * @param openInterest null for cash equities and indices
 */
public record RawCandle(
        Instant openTime,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume,
        Long openInterest) {

    public RawCandle {
        Objects.requireNonNull(openTime, "openTime");
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(high, "high");
        Objects.requireNonNull(low, "low");
        Objects.requireNonNull(close, "close");
    }
}
