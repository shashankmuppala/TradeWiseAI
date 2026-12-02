package com.tradewise.backtest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.analysis.PriceBar;
import com.tradewise.analysis.TechnicalSeriesTest;
import com.tradewise.backtest.BacktestEngine.Plan;
import com.tradewise.backtest.BacktestEngine.Series;
import com.tradewise.backtest.BacktestReport.ClosedTrade;
import com.tradewise.risk.Style;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BacktestEngineTest {

    @Test
    void lookAheadTrapThrows() {
        PriceBar future = TechnicalSeriesTest.bar(5, 100, 101, 99, 100, 1000);
        Instant clock = TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000).time();
        assertThatThrownBy(() -> PointInTimeBars.requireVisible(future, clock)).isInstanceOf(LookAheadException.class);
        PriceBar signal = TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000);
        assertThatThrownBy(() -> BacktestEngine.roundTrip(signal, signal, future, new BigDecimal("90"),
                new BigDecimal("120"), 1, BigDecimal.ZERO)).isInstanceOf(LookAheadException.class);
    }

    @Test
    void knownAnswerMatchesTheHandCalculation() {
        PriceBar signal = TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000);
        PriceBar entry = TechnicalSeriesTest.bar(1, 100, 101, 99, 100, 1000);
        PriceBar exit = TechnicalSeriesTest.bar(2, 110, 121, 109, 115, 1000);
        ClosedTrade trade = BacktestEngine.roundTrip(signal, entry, exit, new BigDecimal("90"), new BigDecimal("120"),
                10, BigDecimal.ZERO);
        assertThat(trade.entryPrice()).isEqualByComparingTo("100.0000");
        assertThat(trade.exitPrice()).isEqualByComparingTo("120.0000");
        assertThat(trade.exitReason()).isEqualTo("TARGET");
        assertThat(trade.buyCharges().brokerage()).isEqualByComparingTo("0");
        assertThat(trade.buyCharges().stt()).isEqualByComparingTo("1.0000");
        assertThat(trade.buyCharges().exchange()).isEqualByComparingTo("0.0300");
        assertThat(trade.buyCharges().sebi()).isEqualByComparingTo("0.0010");
        assertThat(trade.buyCharges().gst()).isEqualByComparingTo("0.0056");
        assertThat(trade.buyCharges().stamp()).isEqualByComparingTo("0.1500");
        assertThat(trade.buyCharges().dp()).isEqualByComparingTo("0");
        assertThat(trade.buyCharges().total()).isEqualByComparingTo("1.1866");
        assertThat(trade.sellCharges().stt()).isEqualByComparingTo("1.2000");
        assertThat(trade.sellCharges().exchange()).isEqualByComparingTo("0.0360");
        assertThat(trade.sellCharges().sebi()).isEqualByComparingTo("0.0012");
        assertThat(trade.sellCharges().gst()).isEqualByComparingTo("0.0067");
        assertThat(trade.sellCharges().stamp()).isEqualByComparingTo("0");
        assertThat(trade.sellCharges().dp()).isEqualByComparingTo("17.7000");
        assertThat(trade.sellCharges().total()).isEqualByComparingTo("18.9439");
        assertThat(trade.grossPnl()).isEqualByComparingTo("200.0000");
        assertThat(trade.netPnl()).isEqualByComparingTo("179.8695");
    }

    @Test
    void aStopIsTakenBeforeATargetOnTheSameBar() {
        PriceBar signal = TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000);
        PriceBar entry = TechnicalSeriesTest.bar(1, 100, 101, 99, 100, 1000);
        PriceBar both = TechnicalSeriesTest.bar(2, 100, 130, 80, 110, 1000);
        ClosedTrade trade = BacktestEngine.roundTrip(signal, entry, both, new BigDecimal("90"), new BigDecimal("120"),
                1, BigDecimal.ZERO);
        assertThat(trade.exitReason()).isEqualTo("STOP");
        assertThat(trade.exitPrice()).isEqualByComparingTo("90.0000");
    }

    @Test
    void identicalInputsProduceIdenticalMetrics() {
        List<Series> universe = List.of(new Series(1, TechnicalSeriesTest.walk(120, 3)));
        BacktestReport first = BacktestEngine.run(universe, RunConfig.swing());
        BacktestReport second = BacktestEngine.run(universe, RunConfig.swing());
        assertThat(first.tradeCount()).isEqualTo(second.tradeCount());
        assertThat(first.netPnl()).isEqualByComparingTo(second.netPnl());
        assertThat(first.warnings()).isEqualTo(second.warnings());
        assertThat(first.slippageSensitivity()).isEqualTo(second.slippageSensitivity());
    }

    @Test
    void reportsCarryBiasCostAndConfidenceWarnings() {
        BacktestReport report = BacktestEngine.run(List.of(new Series(1, TechnicalSeriesTest.walk(80, 2))),
                RunConfig.swing());
        assertThat(report.costScheduleVersion()).isEqualTo(RunConfig.COST_SCHEDULE);
        assertThat(report.costsVerified()).isFalse();
        assertThat(report.warnings()).anyMatch(warning -> warning.startsWith("SURVIVORSHIP_BIAS"));
        assertThat(report.warnings()).anyMatch(warning -> warning.startsWith("COSTS_UNVERIFIED"));
        assertThat(report.warnings()).anyMatch(warning -> warning.startsWith("LOW_TRADE_COUNT"));
        assertThat(report.slippageSensitivity()).containsKeys("0.5", "1", "2", "3");
        assertThat(ReportHtml.render(report)).contains("SURVIVORSHIP_BIAS").contains(RunConfig.COST_SCHEDULE)
                .contains("unverified");
        BacktestReport longer = BacktestEngine.run(List.of(new Series(2, TechnicalSeriesTest.walk(80, 4))),
                RunConfig.swing().withStyle(Style.LONG_TERM));
        assertThat(longer.warnings()).isNotEmpty();
    }

    @Test
    void trainFoldsAreExcludedFromTheHeadlineAndDoubleSlippageCanRemoveTheEdge() {
        List<PriceBar> bars = new ArrayList<>();
        for (int day = 0; day < 8; day++) {
            bars.add(TechnicalSeriesTest.bar(day, 100, 100.2, 99, 100, 1000));
        }
        bars.set(2, TechnicalSeriesTest.bar(2, 100.2, 100.6, 100.1, 100.4, 1000));
        bars.set(7, TechnicalSeriesTest.bar(7, 100.2, 100.6, 100.1, 100.4, 1000));
        Series series = new Series(7, bars);
        List<Plan> plans = List.of(
                new Plan(7, 0, 1, new BigDecimal("90"), new BigDecimal("100.50"), 1000),
                new Plan(7, 5, 6, new BigDecimal("90"), new BigDecimal("100.50"), 1000));
        BacktestReport report = BacktestEngine.fromPlans(List.of(series), plans,
                RunConfig.swing().withSlippage(new BigDecimal("0.10")).withInSampleBars(4));
        assertThat(report.folds().get(0).kind()).isEqualTo("TRAIN");
        assertThat(report.folds().get(0).tradeCount()).isEqualTo(1);
        assertThat(report.tradeCount()).isEqualTo(1);
        assertThat(report.netPnl()).isPositive();
        assertThat(report.slippageSensitivity().get("2")).isNegative();
        assertThat(report.warnings()).contains("FRAGILE_TO_COSTS");
    }

    @Test
    void tenYearsOfFiftyNamesFinishesInsideHalfAMinute() {
        List<Series> universe = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            universe.add(new Series(i + 1, TechnicalSeriesTest.walk(2520, i + 1)));
        }
        long started = System.nanoTime();
        BacktestReport report = BacktestEngine.run(universe, RunConfig.swing());
        double seconds = (System.nanoTime() - started) / 1_000_000_000.0;
        assertThat(seconds).isLessThan(30);
        assertThat(report.warnings()).anyMatch(warning -> warning.startsWith("SURVIVORSHIP_BIAS"));
    }
}
