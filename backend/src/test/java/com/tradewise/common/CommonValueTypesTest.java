package com.tradewise.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class CommonValueTypesTest {

    @Test
    void symbolNormalisesTicker() {
        assertThat(Symbol.nse(" m&m ").toString()).isEqualTo("NSE:M&M");
        assertThat(new Symbol(Exchange.NSE, "NIFTY 50").ticker()).isEqualTo("NIFTY 50");
    }

    @Test
    void symbolRejectsInvalidTickers() {
        assertThatThrownBy(() -> Symbol.nse("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Symbol.nse("RELIANCE;DROP")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void priceUsesFourDecimalPlacesAndRejectsNegatives() {
        assertThat(Price.of("1612.4").toString()).isEqualTo("1612.4000");
        assertThat(Price.of("1612.40")).isEqualTo(Price.of("1612.4"));
        assertThatThrownBy(() -> Price.of("-1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void intervalLooksUpByCode() {
        assertThat(Interval.fromCode("1d")).isEqualTo(Interval.ONE_DAY);
        assertThat(Interval.ONE_HOUR.duration()).isEqualTo(Duration.ofHours(1));
        assertThat(Interval.ONE_DAY.isIntraday()).isFalse();
        assertThatThrownBy(() -> Interval.fromCode("2d")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void clockReportsMarketTimeInIst() {
        ClockPort clock = () -> Instant.parse("2026-12-02T03:45:00Z");

        assertThat(clock.nowInMarketZone().toLocalTime().toString()).isEqualTo("09:15");
    }
}
