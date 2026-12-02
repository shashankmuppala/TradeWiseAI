package com.tradewise.risk;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

public record MarketContext(BigDecimal atr, BigDecimal averageTradedValue, long averageDailyVolume,
        BigDecimal circuitLimit, Instant priceTime, Instant now, Duration freshness, BigDecimal costPerShare,
        BigDecimal slippagePerShare) {

    public MarketContext withValue(BigDecimal averageTradedValue) {
        return new MarketContext(atr, averageTradedValue, averageDailyVolume, circuitLimit, priceTime, now, freshness,
                costPerShare, slippagePerShare);
    }

    public MarketContext withCircuit(BigDecimal circuitLimit) {
        return new MarketContext(atr, averageTradedValue, averageDailyVolume, circuitLimit, priceTime, now, freshness,
                costPerShare, slippagePerShare);
    }

    public MarketContext aged(Duration age) {
        return new MarketContext(atr, averageTradedValue, averageDailyVolume, circuitLimit, now.minus(age), now, freshness,
                costPerShare, slippagePerShare);
    }
}
