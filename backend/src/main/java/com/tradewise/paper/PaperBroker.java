package com.tradewise.paper;

import com.tradewise.analysis.PriceBar;
import com.tradewise.backtest.BacktestEngine;
import com.tradewise.backtest.BacktestReport.ClosedTrade;
import com.tradewise.risk.PortfolioState;
import java.math.BigDecimal;
import java.util.List;

/** Paper fills use the backtest fill and cost model. This type has no broker client. */
public final class PaperBroker {

    private PaperBroker() {
    }

    public static ClosedTrade fill(PriceBar signal, PriceBar entry, PriceBar exit, BigDecimal stop, BigDecimal target,
            int quantity, BigDecimal slippagePerShare) {
        return BacktestEngine.roundTrip(signal, entry, exit, stop, target, quantity, slippagePerShare);
    }

    public static Outcome outcome(ClosedTrade trade, BigDecimal stop, List<PriceBar> path) {
        BigDecimal risk = trade.entryPrice().subtract(stop).multiply(BigDecimal.valueOf(trade.quantity()));
        BigDecimal realizedR = risk.signum() == 0 ? BigDecimal.ZERO
                : trade.netPnl().divide(risk, 4, java.math.RoundingMode.HALF_UP);
        double peak = trade.entryPrice().doubleValue();
        double trough = peak;
        for (PriceBar bar : path) {
            peak = Math.max(peak, bar.high());
            trough = Math.min(trough, bar.low());
        }
        BigDecimal mfe = BigDecimal.valueOf(peak).subtract(trade.entryPrice());
        BigDecimal mae = trade.entryPrice().subtract(BigDecimal.valueOf(trough));
        return new Outcome(trade.exitReason(), realizedR, mfe, mae, trade.netPnl());
    }

    /** Equity and today's loss come from paper P&L, then the risk engine applies its existing limits. */
    public static PortfolioState portfolio(BigDecimal capital, BigDecimal netPnl, BigDecimal todayLoss) {
        return PortfolioState.flat(capital).withEquity(capital.add(netPnl)).withLoss(todayLoss.abs());
    }

    public record Outcome(String exitReason, BigDecimal realizedR, BigDecimal mfe, BigDecimal mae, BigDecimal netPnl) {
    }
}
