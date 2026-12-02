package com.tradewise.backtest;

import com.tradewise.analysis.PriceBar;
import java.time.Instant;
import java.util.List;

/** Bars a decision at {@code asOf} is allowed to see. Later bars are a hard error. */
public final class PointInTimeBars {

    private PointInTimeBars() {
    }

    public static PriceBar requireVisible(PriceBar bar, Instant asOf) {
        if (bar.time().isAfter(asOf)) {
            throw new LookAheadException("bar " + bar.time() + " is after the simulation clock " + asOf);
        }
        return bar;
    }

    public static List<PriceBar> through(List<PriceBar> bars, int inclusiveIndex) {
        PriceBar last = bars.get(inclusiveIndex);
        for (int i = 0; i <= inclusiveIndex; i++) {
            requireVisible(bars.get(i), last.time());
        }
        return List.copyOf(bars.subList(0, inclusiveIndex + 1));
    }
}
