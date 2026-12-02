package com.tradewise.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MarketDataTypesTest {

    private static final ProviderInstrumentRef RELIANCE = new ProviderInstrumentRef(Exchange.NSE, "2885");

    @Test
    void candleRequestRejectsEmptyOrInvertedRanges() {
        Instant t = Instant.parse("2026-01-01T00:00:00Z");
        assertThatThrownBy(() -> new CandleRequest(RELIANCE, Interval.ONE_DAY, t, t))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CandleRequest(RELIANCE, Interval.ONE_DAY, t.plusSeconds(1), t))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void providerTokensAreRestrictedToSafeCharacters() {
        assertThat(new ProviderInstrumentRef(Exchange.NSE, "99926000").toString()).isEqualTo("NSE:99926000");
        assertThatThrownBy(() -> new ProviderInstrumentRef(Exchange.NSE, "28\"85"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProviderInstrumentRef(Exchange.NSE, ""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void capabilitiesRefuseUnsupportedIntervals() {
        ProviderCapabilities caps = new ProviderCapabilities(Set.of(Exchange.NSE),
                Map.of(Interval.ONE_DAY, Duration.ofDays(2000)), List.of(RateBand.perSecond(1)));
        assertThat(caps.supports(Interval.ONE_DAY)).isTrue();
        assertThat(caps.maxSpan(Interval.ONE_DAY)).isEqualTo(Duration.ofDays(2000));
        assertThatThrownBy(() -> caps.maxSpan(Interval.ONE_MINUTE)).isInstanceOf(UnsupportedIntervalException.class);
    }

    @Test
    void sessionIsInactivePastExpiry() {
        Instant expiry = Instant.parse("2026-12-03T00:00:00Z");
        SessionStatus status = new SessionStatus(true, expiry);
        assertThat(status.isActiveAt(expiry.minusSeconds(1))).isTrue();
        assertThat(status.isActiveAt(expiry)).isFalse();
        assertThat(SessionStatus.none().isActiveAt(expiry)).isFalse();
    }

    @Test
    void onlyRateLimitsAndOutagesAreRetryable() {
        assertThat(new RateLimitedException(ProviderKey.ANGEL_ONE, "x").isRetryable()).isTrue();
        assertThat(new ProviderUnavailableException(ProviderKey.ANGEL_ONE, "x", null).isRetryable()).isTrue();
        assertThat(new SessionExpiredException(ProviderKey.ANGEL_ONE, "x").isRetryable()).isFalse();
        assertThat(new ProviderResponseException(ProviderKey.ANGEL_ONE, "AB1004", "x", null).isRetryable())
                .isFalse();
    }
}
