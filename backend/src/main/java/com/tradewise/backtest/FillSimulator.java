package com.tradewise.backtest;

import com.tradewise.analysis.PriceBar;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Long-only fills. A signal at a bar's close is filled on a later bar. A stop and a target on the same bar take the
 * stop. Gap-downs fill at the open.
 */
public final class FillSimulator {

    private FillSimulator() {
    }

    public record Exit(BigDecimal price, String reason) {
    }

    public static boolean isCircuit(PriceBar bar) {
        return bar.open() == bar.high() && bar.high() == bar.low() && bar.low() == bar.close();
    }

    public static BigDecimal buy(PriceBar bar, BigDecimal slippagePerShare) {
        return money(BigDecimal.valueOf(bar.open()).add(slippagePerShare));
    }

    /** Null when this bar hits neither the stop nor the target. */
    public static Exit sell(PriceBar bar, BigDecimal stop, BigDecimal target, BigDecimal slippagePerShare) {
        if (bar.low() <= stop.doubleValue()) {
            double raw = Math.min(stop.doubleValue(), bar.open());
            return new Exit(adverse(raw, slippagePerShare), "STOP");
        }
        if (bar.high() >= target.doubleValue()) {
            double raw = bar.open() >= target.doubleValue() ? bar.open() : target.doubleValue();
            return new Exit(adverse(raw, slippagePerShare), "TARGET");
        }
        return null;
    }

    public static BigDecimal timeExit(PriceBar bar, BigDecimal slippagePerShare) {
        return adverse(bar.close(), slippagePerShare);
    }

    private static BigDecimal adverse(double raw, BigDecimal slippagePerShare) {
        return money(BigDecimal.valueOf(raw).subtract(slippagePerShare).max(new BigDecimal("0.0001")));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(4, RoundingMode.HALF_UP);
    }
}
