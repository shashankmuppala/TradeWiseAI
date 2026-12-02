package com.tradewise.strategy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.analysis.PriceBar;
import com.tradewise.analysis.TechnicalSeriesTest;
import com.tradewise.risk.PortfolioState;
import com.tradewise.risk.Style;
import com.tradewise.strategy.ScanRequest.Signal;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class StrategyEvaluatorTest {

    @Test
    void everyNoTradeReasonCanBeProduced() {
        ScanRequest ready = ScanRequest.technical(Style.SWING, TechnicalSeriesTest.walk(40)).withSignal(Signal.CONFIRMED);
        assertReason(ScanRequest.technical(Style.SWING, TechnicalSeriesTest.walk(10)), "DATA_GAP");
        assertReason(ready.with(null, false, true, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio()), "PROVIDER_UNAVAILABLE");
        Instant stale = ready.bars().getLast().time().plus(Duration.ofDays(10));
        assertReason(ready.with(stale, false, false, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio()), "DATA_STALE");
        assertReason(ready.with(null, true, false, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio()), "DATA_QUALITY_BLOCK");
        assertReason(ready.with(null, false, false, false, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio()), "MARKET_REGIME");
        assertReason(ScanRequest.technical(Style.SWING, cheap()).withSignal(Signal.CONFIRMED), "FILTER_PRICE");
        assertReason(ready.with(null, false, false, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                null, new BigDecimal("20"), false, ready.portfolio()), "FILTER_VOLATILITY");
        assertReason(ready.with(null, false, false, true, BigDecimal.ONE, false, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio()), "FILTER_LIQUIDITY");
        assertReason(ready.with(null, false, false, true, ready.tradedValue(), true, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio()), "EVENT_RISK");
        assertReason(ready.withStyle(Style.INTRADAY).withSignal(Signal.CONFIRMED).with(null, false, false, true,
                ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60, null, new BigDecimal("2"), true,
                ready.portfolio()), "OUTSIDE_TIME_WINDOW");
        ScanRequest fundamental = ready.withStyle(Style.LONG_TERM).withSignal(Signal.CONFIRMED);
        assertReason(fundamental.with(null, false, false, true, ready.tradedValue(), false, "FUNDAMENTAL", false, false,
                60, null, null, false, ready.portfolio()), "FUNDAMENTALS_UNAVAILABLE");
        assertReason(fundamental.with(null, false, false, true, ready.tradedValue(), false, "FUNDAMENTAL", true, false,
                60, null, null, false, ready.portfolio()), "FUNDAMENTALS_FAIL");
        assertReason(ready.withSignal(Signal.NONE), "NO_SETUP");
        assertReason(ready.withSignal(Signal.UNCONFIRMED), "UNCONFIRMED_SIGNAL");
        assertReason(ready.with(null, false, false, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 90,
                null, null, false, ready.portfolio()), "LOW_SCORE");
        assertReason(ready.with(null, false, false, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                ready.bars().getLast().close() == 0 ? null : BigDecimal.valueOf(ready.bars().getLast().close() + 0.1),
                null, false, ready.portfolio()), "TARGET_BLOCKED");
        assertReason(ready.with(null, false, false, true, ready.tradedValue(), false, "TECHNICAL_ONLY", false, false, 60,
                null, null, false, ready.portfolio().withEquity(new BigDecimal("400000"))), "RISK_DRAWDOWN_PAUSE");
    }

    @Test
    void theSameInputsAlwaysHashTheSameWay() {
        ScanRequest request = ScanRequest.technical(Style.SWING, TechnicalSeriesTest.walk(40)).withSignal(Signal.CONFIRMED);
        Evaluation first = StrategyEvaluator.evaluate(request);
        Evaluation second = StrategyEvaluator.evaluate(request);
        assertThat(first).isEqualTo(second);
        assertThat(first.inputsHash()).hasSize(64);
    }

    @Test
    void technicalOnlyBuysAreCappedAndLabelled() {
        ScanRequest request = ScanRequest.technical(Style.LONG_TERM, TechnicalSeriesTest.walk(40)).withSignal(Signal.CONFIRMED);
        Evaluation evaluation = StrategyEvaluator.evaluate(request);
        if ("BUY".equals(evaluation.decision())) {
            assertThat(evaluation.score()).isLessThanOrEqualTo(60);
            assertThat(evaluation.reasons()).contains(StrategyEvaluator.TECHNICAL_ONLY);
        } else {
            assertThat(evaluation.decision()).isEqualTo("NO_TRADE");
        }
    }

    @Test
    void staleOrBlockedDataIsNeverABuy() {
        ScanRequest stale = ScanRequest.technical(Style.SWING, TechnicalSeriesTest.walk(40));
        Instant asOf = stale.bars().getLast().time().plus(Duration.ofDays(8));
        Evaluation evaluation = StrategyEvaluator.evaluate(stale.with(asOf, true, false, true, stale.tradedValue(), false,
                "TECHNICAL_ONLY", false, false, 60, null, null, false, stale.portfolio()));
        assertThat(evaluation.decision()).isEqualTo("NO_TRADE");
        assertThat(evaluation.reasons()).contains("DATA_STALE");
    }

    @Test
    void aFiftyNameScanFinishesInsideAMinute() {
        List<List<PriceBar>> names = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            names.add(TechnicalSeriesTest.walk(250, i + 1));
        }
        long started = System.nanoTime();
        for (List<PriceBar> bars : names) {
            StrategyEvaluator.evaluate(ScanRequest.technical(Style.SWING, bars));
            StrategyEvaluator.evaluate(ScanRequest.technical(Style.LONG_TERM, bars));
        }
        assertThat((System.nanoTime() - started) / 1_000_000_000.0).isLessThan(60);
    }

    @Test
    void strategyConfigRequiresStyleAndMinScore() {
        assertThat(StrategyConfig.hash("{\"style\":\"SWING\",\"minScore\":60}")).hasSize(64);
        assertThatThrownBy(() -> StrategyConfig.hash("{}")).isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertReason(ScanRequest request, String reason) {
        Evaluation evaluation = StrategyEvaluator.evaluate(request);
        assertThat(evaluation.decision()).isEqualTo("NO_TRADE");
        assertThat(evaluation.reasons()).contains(reason);
    }

    private static List<PriceBar> cheap() {
        java.util.ArrayList<PriceBar> bars = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            bars.add(TechnicalSeriesTest.bar(i, 10, 11, 9, 10, 1000));
        }
        return bars;
    }
}
