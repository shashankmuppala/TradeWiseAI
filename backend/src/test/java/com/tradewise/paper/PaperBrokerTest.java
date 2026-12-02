package com.tradewise.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.tradewise.analysis.TechnicalSeriesTest;
import com.tradewise.backtest.BacktestEngine;
import com.tradewise.backtest.BacktestReport.ClosedTrade;
import com.tradewise.risk.MarketContext;
import com.tradewise.risk.RiskEngine;
import com.tradewise.risk.RiskPolicy;
import com.tradewise.risk.Style;
import com.tradewise.risk.TradeProposal;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaperBrokerTest {

    @Test
    void aPaperFillDoesNotCallABroker() {
        WireMockServer server = new WireMockServer(0);
        server.start();
        try {
            PaperBroker.fill(TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000),
                    TechnicalSeriesTest.bar(1, 100, 101, 99, 100, 1000),
                    TechnicalSeriesTest.bar(2, 110, 121, 109, 115, 1000),
                    new BigDecimal("90"), new BigDecimal("120"), 10, BigDecimal.ZERO);
            assertThat(server.getAllServeEvents()).isEmpty();
        } finally {
            server.stop();
        }
    }

    @Test
    void aReplayMatchesTheBacktestOfTheSameBars() {
        var signal = TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000);
        var entry = TechnicalSeriesTest.bar(1, 100, 101, 99, 100, 1000);
        var exit = TechnicalSeriesTest.bar(2, 110, 121, 109, 115, 1000);
        BigDecimal stop = new BigDecimal("90");
        BigDecimal target = new BigDecimal("120");
        BigDecimal slippage = new BigDecimal("0.50");
        ClosedTrade paper = PaperBroker.fill(signal, entry, exit, stop, target, 10, slippage);
        ClosedTrade backtest = BacktestEngine.roundTrip(signal, entry, exit, stop, target, 10, slippage);
        assertThat(paper).isEqualTo(backtest);
        assertThat(paper.entryPrice()).isEqualByComparingTo("100.5000");
        assertThat(paper.exitPrice()).isEqualByComparingTo("119.5000");
    }

    @Test
    void paperLossesTightenDrawdownAndDailyLoss() {
        RiskEngine engine = new RiskEngine();
        Instant now = Instant.parse("2026-01-05T10:00:00Z");
        MarketContext market = new MarketContext(new BigDecimal("4"), new BigDecimal("1000000000"), 1_000_000, null, now,
                now, Duration.ofDays(1), BigDecimal.ZERO, BigDecimal.ZERO);
        TradeProposal swing = new TradeProposal(Style.SWING, new BigDecimal("100"), new BigDecimal("95"),
                new BigDecimal("120"), "IT", 80);
        assertThat(engine.evaluate(swing, PaperBroker.portfolio(new BigDecimal("500000"), BigDecimal.ZERO, BigDecimal.ZERO),
                market, RiskPolicy.defaults()).approved()).isTrue();
        assertThat(engine.evaluate(swing, PaperBroker.portfolio(new BigDecimal("500000"), new BigDecimal("-80000"),
                BigDecimal.ZERO), market, RiskPolicy.defaults()).failed("RISK_DRAWDOWN_PAUSE")).isTrue();
        MarketContext intradayMarket = new MarketContext(new BigDecimal("0.5"), new BigDecimal("1000000000"), 1_000_000,
                null, now, now, Duration.ofDays(1), BigDecimal.ZERO, BigDecimal.ZERO);
        TradeProposal intraday = new TradeProposal(Style.INTRADAY, new BigDecimal("100"), new BigDecimal("99"),
                new BigDecimal("102"), "IT", 80);
        assertThat(engine.evaluate(intraday, PaperBroker.portfolio(new BigDecimal("500000"), BigDecimal.ZERO,
                new BigDecimal("10000")), intradayMarket, RiskPolicy.defaults()).failed("RISK_DAILY_LOSS")).isTrue();
    }

    @Test
    void outcomeRecordsExcursionWithoutEditingTheIdea() {
        ClosedTrade trade = PaperBroker.fill(TechnicalSeriesTest.bar(0, 100, 101, 99, 100, 1000),
                TechnicalSeriesTest.bar(1, 100, 101, 99, 100, 1000),
                TechnicalSeriesTest.bar(2, 110, 121, 109, 115, 1000),
                new BigDecimal("90"), new BigDecimal("120"), 10, BigDecimal.ZERO);
        PaperBroker.Outcome outcome = PaperBroker.outcome(trade, new BigDecimal("90"),
                List.of(TechnicalSeriesTest.bar(2, 110, 121, 109, 115, 1000)));
        assertThat(outcome.exitReason()).isEqualTo("TARGET");
        assertThat(outcome.mfe()).isEqualByComparingTo("21");
        assertThat(outcome.mae()).isEqualByComparingTo("0");
        assertThat(outcome.netPnl()).isEqualByComparingTo(trade.netPnl());
    }
}
