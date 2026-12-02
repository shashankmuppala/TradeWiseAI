package com.tradewise.common;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Single source of "now" for all decision logic. Live code uses the system clock; backtests supply a
 * simulation clock so that no component can observe data from after the decision time.
 */
public interface ClockPort {

    ZoneId MARKET_ZONE = ZoneId.of("Asia/Kolkata");

    Instant now();

    default ZonedDateTime nowInMarketZone() {
        return now().atZone(MARKET_ZONE);
    }
}
