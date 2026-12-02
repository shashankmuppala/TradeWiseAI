package com.tradewise.backtest;

import com.tradewise.risk.ChargeCalculator;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record BacktestReport(int tradeCount, BigDecimal netPnl, BigDecimal grossPnl, BigDecimal charges,
        String costScheduleVersion, boolean costsVerified, String universeMode, List<String> warnings,
        Map<String, BigDecimal> slippageSensitivity, List<Fold> folds, List<ClosedTrade> trades,
        List<EquityPoint> equity) {

    public record Fold(int foldNo, String kind, int tradeCount, BigDecimal netPnl) {
    }

    public record EquityPoint(Instant time, BigDecimal equity, BigDecimal drawdown) {
    }

    public record ClosedTrade(long instrumentId, Instant entryTime, BigDecimal entryPrice, Instant exitTime,
            BigDecimal exitPrice, int quantity, BigDecimal grossPnl, ChargeCalculator.Breakdown buyCharges,
            ChargeCalculator.Breakdown sellCharges, BigDecimal slippageCost, BigDecimal netPnl, String exitReason,
            String fold) {
    }
}
