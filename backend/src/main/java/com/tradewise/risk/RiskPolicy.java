package com.tradewise.risk;

import java.math.BigDecimal;

/** Conservative paper-trading defaults. They are not advice about the user's own money. */
public record RiskPolicy(BigDecimal capital, BigDecimal riskPerTradePct, BigDecimal maxDailyLossPct,
        BigDecimal maxOpenRiskPct, BigDecimal maxPositionPct, BigDecimal maxSectorPct, BigDecimal maxGrossExposurePct,
        int maxPositionsLongTerm, int maxPositionsSwing, int maxPositionsIntraday, BigDecimal minRiskRewardLongTerm,
        BigDecimal minRiskRewardSwing, BigDecimal minRiskRewardIntraday, BigDecimal minStopAtrLongTerm,
        BigDecimal minStopAtrSwing, BigDecimal minStopAtrIntraday, BigDecimal maxStopPctLongTerm,
        BigDecimal maxStopPctSwing, BigDecimal maxStopPctIntraday, BigDecimal maxAtrPctSwing, BigDecimal maxAtrPctIntraday,
        BigDecimal minTradedValueLongTerm, BigDecimal minTradedValueSwing, BigDecimal minTradedValueIntraday,
        BigDecimal maxPctOfAdv, BigDecimal maxDrawdownPct, BigDecimal drawdownHalveAt, boolean volatilityScaled,
        BigDecimal targetAtrPct, BigDecimal minRiskAmount) {

    public static RiskPolicy defaults() {
        return new RiskPolicy(new BigDecimal("500000"), new BigDecimal("0.01"), new BigDecimal("0.02"),
                new BigDecimal("0.06"), new BigDecimal("0.20"), new BigDecimal("0.35"), BigDecimal.ONE,
                15, 6, 3, new BigDecimal("2.0"), new BigDecimal("2.0"), new BigDecimal("1.5"),
                new BigDecimal("1.5"), BigDecimal.ONE, new BigDecimal("0.75"), new BigDecimal("0.15"),
                new BigDecimal("0.08"), new BigDecimal("0.015"), new BigDecimal("0.06"), new BigDecimal("0.04"),
                new BigDecimal("250000000"), new BigDecimal("500000000"), new BigDecimal("1000000000"),
                new BigDecimal("0.01"), new BigDecimal("0.15"), new BigDecimal("0.08"), false, new BigDecimal("0.02"),
                new BigDecimal("500"));
    }

    public int maxPositions(Style style) {
        return switch (style) {
            case LONG_TERM -> maxPositionsLongTerm;
            case SWING -> maxPositionsSwing;
            case INTRADAY -> maxPositionsIntraday;
        };
    }

    public BigDecimal minRiskReward(Style style) {
        return switch (style) {
            case LONG_TERM -> minRiskRewardLongTerm;
            case SWING -> minRiskRewardSwing;
            case INTRADAY -> minRiskRewardIntraday;
        };
    }

    public BigDecimal minStopAtr(Style style) {
        return switch (style) {
            case LONG_TERM -> minStopAtrLongTerm;
            case SWING -> minStopAtrSwing;
            case INTRADAY -> minStopAtrIntraday;
        };
    }

    public BigDecimal maxStopPct(Style style) {
        return switch (style) {
            case LONG_TERM -> maxStopPctLongTerm;
            case SWING -> maxStopPctSwing;
            case INTRADAY -> maxStopPctIntraday;
        };
    }

    public BigDecimal maxAtrPct(Style style) {
        if (style == Style.INTRADAY) {
            return maxAtrPctIntraday;
        }
        return maxAtrPctSwing;
    }

    public BigDecimal minTradedValue(Style style) {
        return switch (style) {
            case LONG_TERM -> minTradedValueLongTerm;
            case SWING -> minTradedValueSwing;
            case INTRADAY -> minTradedValueIntraday;
        };
    }
}
