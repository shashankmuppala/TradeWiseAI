package com.tradewise.backtest;

import com.tradewise.risk.Style;
import java.math.BigDecimal;

public record RunConfig(Style style, BigDecimal slippagePerShare, String universeMode, String costScheduleVersion,
        boolean costsVerified, int inSampleBars, BigDecimal startingCapital) {

    public static final String COST_SCHEDULE = "illustrative-2026-12-02";

    public static RunConfig swing() {
        return new RunConfig(Style.SWING, new BigDecimal("0.50"), "CURRENT_CONSTITUENTS", COST_SCHEDULE, false, 0,
                new BigDecimal("500000"));
    }

    public RunConfig withStyle(Style style) {
        return new RunConfig(style, slippagePerShare, universeMode, costScheduleVersion, costsVerified, inSampleBars,
                startingCapital);
    }

    public RunConfig withInSampleBars(int inSampleBars) {
        return new RunConfig(style, slippagePerShare, universeMode, costScheduleVersion, costsVerified, inSampleBars,
                startingCapital);
    }

    public RunConfig withSlippage(BigDecimal slippagePerShare) {
        return new RunConfig(style, slippagePerShare, universeMode, costScheduleVersion, costsVerified, inSampleBars,
                startingCapital);
    }
}
