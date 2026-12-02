package com.tradewise.marketdata;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Compares two providers' closes on the same bar. A wide gap is reported, not silently averaged. */
public final class Divergence {

    private Divergence() {
    }

    public static String report(List<RawCandle> left, List<RawCandle> right, BigDecimal thresholdPercent) {
        BigDecimal worst = BigDecimal.ZERO;
        int compared = 0;
        for (RawCandle bar : left) {
            for (RawCandle other : right) {
                if (!bar.openTime().equals(other.openTime()) || bar.close().signum() == 0) {
                    continue;
                }
                compared++;
                BigDecimal gap = bar.close().subtract(other.close()).abs()
                        .multiply(new BigDecimal("100"))
                        .divide(bar.close(), 4, RoundingMode.HALF_UP);
                if (gap.compareTo(worst) > 0) {
                    worst = gap;
                }
            }
        }
        if (compared == 0) {
            return "NO_OVERLAP";
        }
        return worst.compareTo(thresholdPercent) > 0 ? "DIVERGED " + worst.toPlainString() : "WITHIN " + worst.toPlainString();
    }
}
