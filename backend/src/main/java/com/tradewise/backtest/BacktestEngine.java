package com.tradewise.backtest;

import com.tradewise.analysis.PriceBar;
import com.tradewise.backtest.BacktestReport.ClosedTrade;
import com.tradewise.backtest.BacktestReport.EquityPoint;
import com.tradewise.backtest.BacktestReport.Fold;
import com.tradewise.risk.ChargeCalculator;
import com.tradewise.strategy.Evaluation;
import com.tradewise.strategy.ScanRequest;
import com.tradewise.strategy.StrategyEvaluator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Daily and hourly simulation. Signals use only bars that have already closed, and fill on a later bar. */
public final class BacktestEngine {

    public record Series(long instrumentId, List<PriceBar> bars) {
    }

    public record Plan(long instrumentId, int signalIndex, int entryIndex, BigDecimal stop, BigDecimal target,
            int quantity) {
    }

    private static final List<BigDecimal> SENSITIVITY = List.of(
            new BigDecimal("0.5"), BigDecimal.ONE, new BigDecimal("2"), new BigDecimal("3"));

    private BacktestEngine() {
    }

    public static BacktestReport run(List<Series> universe, RunConfig config) {
        List<Plan> plans = new ArrayList<>();
        for (Series series : universe) {
            plans.addAll(plan(series, config));
        }
        return fromPlans(universe, plans, config);
    }

    public static BacktestReport fromPlans(List<Series> universe, List<Plan> plans, RunConfig config) {
        Map<String, BigDecimal> sensitivity = new LinkedHashMap<>();
        List<ClosedTrade> atBase = List.of();
        for (BigDecimal factor : SENSITIVITY) {
            List<ClosedTrade> priced = price(universe, plans, config.slippagePerShare().multiply(factor), config);
            sensitivity.put(factor.stripTrailingZeros().toPlainString(), netOf(priced, "TEST"));
            if (factor.compareTo(BigDecimal.ONE) == 0) {
                atBase = priced;
            }
        }
        return assemble(atBase, sensitivity, config);
    }

    /**
     * One round trip whose exit bar is already known. Used for the hand-calculated cost check. The signal bar is not a
     * fill.
     */
    public static ClosedTrade roundTrip(PriceBar signal, PriceBar entry, PriceBar exit, BigDecimal stop,
            BigDecimal target, int quantity, BigDecimal slippagePerShare) {
        PointInTimeBars.requireVisible(signal, signal.time());
        if (!entry.time().isAfter(signal.time())) {
            throw new LookAheadException("a signal cannot fill on its own bar");
        }
        if (exit.time().isBefore(entry.time())) {
            throw new LookAheadException("the exit bar is before the entry");
        }
        BigDecimal entryPrice = FillSimulator.buy(entry, slippagePerShare);
        FillSimulator.Exit sold = FillSimulator.sell(exit, stop, target, slippagePerShare);
        if (sold == null) {
            throw new IllegalStateException("the exit bar did not reach the stop or the target");
        }
        return settle(1L, entry.time(), entryPrice, exit.time(), sold.price(), quantity, slippagePerShare,
                sold.reason(), "TEST");
    }

    private static List<Plan> plan(Series series, RunConfig config) {
        List<PriceBar> bars = series.bars();
        List<Plan> plans = new ArrayList<>();
        int i = 30;
        while (i < bars.size() - 1) {
            List<PriceBar> window = PointInTimeBars.through(bars, i);
            if (window.size() > 80) {
                window = window.subList(window.size() - 80, window.size());
            }
            Evaluation evaluation = StrategyEvaluator.evaluate(ScanRequest.technical(config.style(), window));
            if (!"BUY".equals(evaluation.decision()) || evaluation.risk() == null || !evaluation.risk().approved()
                    || evaluation.risk().quantity() < 1 || evaluation.stop() == null || evaluation.target() == null) {
                i++;
                continue;
            }
            int entry = i + 1;
            if (!bars.get(entry).time().isAfter(bars.get(i).time())) {
                throw new LookAheadException("entry bar is not after the signal");
            }
            if (FillSimulator.isCircuit(bars.get(entry))) {
                i = entry;
                continue;
            }
            plans.add(new Plan(series.instrumentId(), i, entry, evaluation.stop(), evaluation.target(),
                    evaluation.risk().quantity()));
            i = findExit(bars, entry, evaluation.stop(), evaluation.target()) + 1;
        }
        return plans;
    }

    private static int findExit(List<PriceBar> bars, int entryIndex, BigDecimal stop, BigDecimal target) {
        for (int i = entryIndex; i < bars.size(); i++) {
            if (FillSimulator.sell(bars.get(i), stop, target, BigDecimal.ZERO) != null) {
                return i;
            }
        }
        return bars.size() - 1;
    }

    private static List<ClosedTrade> price(List<Series> universe, List<Plan> plans, BigDecimal slippage,
            RunConfig config) {
        Map<Long, List<PriceBar>> byId = new LinkedHashMap<>();
        for (Series series : universe) {
            byId.put(series.instrumentId(), series.bars());
        }
        List<ClosedTrade> trades = new ArrayList<>();
        for (Plan plan : plans) {
            List<PriceBar> bars = byId.get(plan.instrumentId());
            PriceBar entryBar = bars.get(plan.entryIndex());
            BigDecimal entryPrice = FillSimulator.buy(entryBar, slippage);
            int exitIndex = findExit(bars, plan.entryIndex(), plan.stop(), plan.target());
            PriceBar exitBar = bars.get(exitIndex);
            FillSimulator.Exit sold = FillSimulator.sell(exitBar, plan.stop(), plan.target(), slippage);
            String reason = "TIME";
            BigDecimal exitPrice = FillSimulator.timeExit(exitBar, slippage);
            if (sold != null) {
                reason = sold.reason();
                exitPrice = sold.price();
            }
            String fold = plan.signalIndex() < config.inSampleBars() ? "TRAIN" : "TEST";
            trades.add(settle(plan.instrumentId(), entryBar.time(), entryPrice, exitBar.time(), exitPrice,
                    plan.quantity(), slippage, reason, fold));
        }
        trades.sort(Comparator.comparing(ClosedTrade::exitTime).thenComparing(ClosedTrade::instrumentId));
        return trades;
    }

    private static ClosedTrade settle(long instrumentId, Instant entryTime, BigDecimal entryPrice, Instant exitTime,
            BigDecimal exitPrice, int quantity, BigDecimal slippagePerShare, String reason, String fold) {
        ChargeCalculator.Breakdown buy = ChargeCalculator.fill(true, true, entryPrice, quantity, false);
        ChargeCalculator.Breakdown sell = ChargeCalculator.fill(true, false, exitPrice, quantity, true);
        BigDecimal gross = exitPrice.subtract(entryPrice).multiply(BigDecimal.valueOf(quantity));
        BigDecimal charges = buy.total().add(sell.total());
        BigDecimal slippageCost = slippagePerShare.multiply(BigDecimal.valueOf(2L * quantity));
        BigDecimal net = gross.subtract(charges);
        return new ClosedTrade(instrumentId, entryTime, entryPrice, exitTime, exitPrice, quantity, gross, buy, sell,
                slippageCost, net, reason, fold);
    }

    private static BacktestReport assemble(List<ClosedTrade> trades, Map<String, BigDecimal> sensitivity,
            RunConfig config) {
        List<ClosedTrade> test = trades.stream().filter(trade -> "TEST".equals(trade.fold())).toList();
        BigDecimal net = sum(test, ClosedTrade::netPnl);
        BigDecimal gross = sum(test, ClosedTrade::grossPnl);
        BigDecimal charges = BigDecimal.ZERO;
        for (ClosedTrade trade : test) {
            charges = charges.add(trade.buyCharges().total()).add(trade.sellCharges().total());
        }
        List<String> warnings = new ArrayList<>();
        if ("CURRENT_CONSTITUENTS".equals(config.universeMode())) {
            warnings.add("SURVIVORSHIP_BIAS: universe is today's constituents; results are likely optimistic");
        }
        if (!config.costsVerified()) {
            warnings.add("COSTS_UNVERIFIED: schedule " + config.costScheduleVersion()
                    + " is illustrative until checked against a contract note");
        }
        if (test.size() < 100) {
            warnings.add("LOW_TRADE_COUNT: fewer than 100 test trades");
        }
        BigDecimal atTwo = sensitivity.get("2");
        if (net.signum() > 0 && atTwo != null && atTwo.signum() <= 0) {
            warnings.add("FRAGILE_TO_COSTS");
        }
        warnings.add("NOT_VALIDATED: this run does not meet the paper-promotion bar");
        List<Fold> folds = List.of(
                new Fold(0, "TRAIN", (int) trades.stream().filter(trade -> "TRAIN".equals(trade.fold())).count(),
                        netOf(trades, "TRAIN")),
                new Fold(1, "TEST", test.size(), net));
        return new BacktestReport(test.size(), net, gross, charges, config.costScheduleVersion(),
                config.costsVerified(), config.universeMode(), List.copyOf(warnings), Map.copyOf(sensitivity), folds,
                trades, equity(test, config.startingCapital()));
    }

    private static List<EquityPoint> equity(List<ClosedTrade> trades, BigDecimal start) {
        List<EquityPoint> points = new ArrayList<>();
        BigDecimal equity = start;
        BigDecimal peak = start;
        Instant time = trades.isEmpty() ? Instant.EPOCH : trades.get(0).entryTime();
        points.add(new EquityPoint(time, equity, BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)));
        for (ClosedTrade trade : trades) {
            equity = equity.add(trade.netPnl());
            if (equity.compareTo(peak) > 0) {
                peak = equity;
            }
            BigDecimal drawdown = peak.signum() == 0 ? BigDecimal.ZERO
                    : peak.subtract(equity).divide(peak, 4, RoundingMode.HALF_UP);
            points.add(new EquityPoint(trade.exitTime(), equity, drawdown));
        }
        return List.copyOf(points);
    }

    private static BigDecimal netOf(List<ClosedTrade> trades, String fold) {
        return sum(trades.stream().filter(trade -> fold.equals(trade.fold())).toList(), ClosedTrade::netPnl);
    }

    private static BigDecimal sum(List<ClosedTrade> trades, java.util.function.Function<ClosedTrade, BigDecimal> field) {
        BigDecimal total = BigDecimal.ZERO;
        for (ClosedTrade trade : trades) {
            total = total.add(field.apply(trade));
        }
        return total;
    }
}
