package com.tradewise.marketdata;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a provider can serve and how fast. Ingestion chunks and throttles from these values alone, so no
 * provider-specific limits leak into ingestion code.
 *
 * @param maxSpanPerRequest longest {@code [from, to)} range one candle request may cover, per interval
 * @param candleRateLimits every band must be respected simultaneously
 */
public record ProviderCapabilities(
        Set<Exchange> exchanges,
        Map<Interval, Duration> maxSpanPerRequest,
        List<RateBand> candleRateLimits) {

    public ProviderCapabilities {
        exchanges = Set.copyOf(exchanges);
        maxSpanPerRequest = Map.copyOf(maxSpanPerRequest);
        candleRateLimits = List.copyOf(candleRateLimits);
        if (candleRateLimits.isEmpty()) {
            throw new IllegalArgumentException("At least one rate band is required");
        }
    }

    public boolean supports(Interval interval) {
        return maxSpanPerRequest.containsKey(interval);
    }

    public Duration maxSpan(Interval interval) {
        Duration span = maxSpanPerRequest.get(interval);
        if (span == null) {
            throw new UnsupportedIntervalException(interval);
        }
        return span;
    }
}
