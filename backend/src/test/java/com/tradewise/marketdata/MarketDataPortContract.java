package com.tradewise.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.common.Interval;

/** Checks every read-only adapter meets the same port rules. */
public final class MarketDataPortContract {

    private MarketDataPortContract() {
    }

    public static void check(MarketDataPort port, CandleRequest request) {
        assertThat(port.providerKey()).isNotNull();
        assertThat(port.capabilities().supports(Interval.ONE_DAY)).isTrue();
        assertThat(port.capabilities().candleRateLimits()).isNotEmpty();
        assertThat(port.instruments()).isEmpty();
        assertThatThrownBy(() -> port.candles(request)).isInstanceOf(SessionExpiredException.class);
    }
}
