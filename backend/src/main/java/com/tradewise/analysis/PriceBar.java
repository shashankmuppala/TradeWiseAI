package com.tradewise.analysis;

import java.time.Instant;

/** One OHLC bar. Analysis sees adjusted prices; the database keeps the raw print. */
public record PriceBar(Instant time, double open, double high, double low, double close, double volume) {

    public double body() {
        return Math.abs(close - open);
    }

    public double range() {
        return high - low;
    }

    public double upperShadow() {
        return high - Math.max(open, close);
    }

    public double lowerShadow() {
        return Math.min(open, close) - low;
    }

    public boolean bullish() {
        return close > open;
    }

    public boolean bearish() {
        return close < open;
    }
}
