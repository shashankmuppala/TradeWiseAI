package com.tradewise.risk;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RiskEngineTest {

    private final RiskEngine engine = new RiskEngine();
    private final Instant now = Instant.parse("2026-01-05T10:00:00Z");

    @Test
    void theDocumentedInfyExampleCapsSizeAtTwentyPercent() {
        TradeProposal proposal = new TradeProposal(Style.SWING, bd("1612.40"), bd("1571.80"), bd("1800"), "IT", 100);
        RiskDecision decision = engine.evaluate(proposal, PortfolioState.flat(bd("500000")),
                market(bd("40"), bd("0"), bd("0.45"), 10_000_000), RiskPolicy.defaults());
        assertThat(decision.approved()).isTrue();
        assertThat(decision.quantity()).isEqualTo(62);
        assertThat(decision.checks()).anyMatch(check -> check.code().equals("RISK_POSITION_CAP") && check.sizeCap() != null
                && check.sizeCap() == 62);
        RiskDecision sameIdea = engine.evaluate(
                new TradeProposal(Style.SWING, bd("1612.40"), bd("1571.80"), bd("1800"), "IT", 0),
                PortfolioState.flat(bd("500000")), market(bd("40"), bd("0"), bd("0.45"), 10_000_000), RiskPolicy.defaults());
        assertThat(sameIdea.quantity()).isEqualTo(decision.quantity());
    }

    @Test
    void aPerfectScoreWithAPoorRewardIsRejected() {
        TradeProposal proposal = new TradeProposal(Style.SWING, bd("100"), bd("95"), bd("101"), "IT", 100);
        RiskDecision decision = engine.evaluate(proposal, PortfolioState.flat(bd("500000")), baseMarket(), RiskPolicy.defaults());
        assertThat(decision.approved()).isFalse();
        assertThat(decision.failed("RISK_MIN_RR")).isTrue();
        assertThat(decision.quantity()).isZero();
    }

    @Test
    void everyCheckHasABoundary() {
        assertThat(reject(new TradeProposal(Style.SWING, bd("100"), null, bd("120"), "IT", 0), baseState(), baseMarket()))
                .contains("RISK_STOP_MISSING");
        assertThat(reject(new TradeProposal(Style.SWING, bd("100"), bd("100"), bd("120"), "IT", 0), baseState(), baseMarket()))
                .contains("RISK_STOP_SIDE");
        assertThat(reject(baseProposal(bd("96")), baseState(), market(bd("5"), bd("0"), bd("0"), 1_000_000)))
                .contains("RISK_STOP_TOO_TIGHT");
        assertThat(engine.evaluate(baseProposal(bd("95")), baseState(), market(bd("5"), bd("0"), bd("0"), 1_000_000),
                RiskPolicy.defaults()).failed("RISK_STOP_TOO_TIGHT")).isFalse();
        assertThat(reject(baseProposal(bd("90")), baseState(), baseMarket())).contains("RISK_STOP_TOO_WIDE");
        assertThat(reject(new TradeProposal(Style.SWING, bd("100"), bd("95"), bd("109"), "IT", 0), baseState(), baseMarket()))
                .contains("RISK_MIN_RR");
        assertThat(reject(baseProposal(bd("95")), baseState(), market(bd("7"), bd("0"), bd("0"), 1_000_000)))
                .contains("RISK_VOLATILITY");
        assertThat(reject(baseProposal(bd("95")), baseState(), market(bd("4"), bd("0"), bd("0"), 1_000_000)
                .withValue(bd("100"))))
                .contains("RISK_LIQUIDITY");
        assertThat(engine.evaluate(baseProposal(bd("95")), baseState(), market(bd("4"), bd("0"), bd("0"), 100),
                RiskPolicy.defaults()).checks()).anyMatch(check -> "RISK_ADV_CAP".equals(check.code()) && Integer.valueOf(1).equals(check.sizeCap()));
        PortfolioState sector = baseState().withSector(bd("175000"));
        assertThat(engine.evaluate(baseProposal(bd("95")), sector, baseMarket(), RiskPolicy.defaults()).checks())
                .anyMatch(check -> "RISK_SECTOR_CAP".equals(check.code()) && check.sizeCap() != null);
        PortfolioState gross = baseState().withGross(bd("450000"));
        assertThat(engine.evaluate(baseProposal(bd("95")), gross, baseMarket(), RiskPolicy.defaults()).checks())
                .anyMatch(check -> "RISK_GROSS_EXPOSURE".equals(check.code()));
        assertThat(reject(baseProposal(bd("95")), baseState().withOpenRisk(bd("30000")), baseMarket()))
                .contains("RISK_OPEN_RISK");
        assertThat(reject(baseProposal(bd("95")), baseState().withPositions(6), baseMarket())).contains("RISK_MAX_POSITIONS");
        assertThat(reject(new TradeProposal(Style.INTRADAY, bd("100"), bd("99"), bd("102"), "IT", 0),
                baseState().withLoss(bd("10000")), market(bd("0.5"), bd("0"), bd("0"), 1_000_000)))
                .contains("RISK_DAILY_LOSS");
        assertThat(engine.evaluate(baseProposal(bd("95")), baseState().withLoss(bd("10000")), baseMarket(), RiskPolicy.defaults())
                .failed("RISK_DAILY_LOSS")).isFalse();
        assertThat(reject(baseProposal(bd("95")), baseState().withEquity(bd("425000")), baseMarket()))
                .contains("RISK_DRAWDOWN_PAUSE");
        assertThat(reject(baseProposal(bd("95")), baseState().withCooldown(), baseMarket())).contains("RISK_COOLDOWN");
        assertThat(reject(baseProposal(bd("95")), baseState().withDuplicate(), baseMarket())).contains("RISK_DUPLICATE");
        assertThat(reject(baseProposal(bd("95")), baseState(), baseMarket().withCircuit(bd("102")))).contains("RISK_CIRCUIT_PROXIMITY");
        assertThat(reject(baseProposal(bd("95")), baseState().withCash(bd("10")), baseMarket())).contains("RISK_MIN_QTY");
        assertThat(reject(baseProposal(bd("95")), baseState(), baseMarket().aged(Duration.ofDays(5)))).contains("RISK_DATA_FRESHNESS");
    }

    @Test
    void drawdownPauseBlocksEveryStyleAndDailyLossBlocksOnlyIntraday() {
        PortfolioState paused = baseState().withEquity(bd("400000"));
        assertThat(engine.evaluate(baseProposal(bd("95")), paused, baseMarket(), RiskPolicy.defaults()).approved()).isFalse();
        assertThat(engine.evaluate(new TradeProposal(Style.LONG_TERM, bd("100"), bd("90"), bd("130"), "IT", 0), paused,
                market(bd("4"), bd("0"), bd("0"), 1_000_000), RiskPolicy.defaults()).approved()).isFalse();
    }

    @Test
    void quantityNeverExceedsRiskOrCaps() {
        Random random = new Random(4);
        RiskPolicy policy = RiskPolicy.defaults();
        for (int i = 0; i < 200; i++) {
            BigDecimal entry = BigDecimal.valueOf(50 + random.nextInt(2000));
            BigDecimal stop = entry.subtract(BigDecimal.valueOf(1 + random.nextInt(20)));
            BigDecimal target = entry.add(entry.subtract(stop).multiply(BigDecimal.valueOf(2 + random.nextInt(3))));
            PortfolioState state = PortfolioState.flat(policy.capital()).withCash(policy.capital());
            RiskDecision decision = engine.evaluate(new TradeProposal(Style.SWING, entry, stop, target, "IT", random.nextInt(101)),
                    state, market(entry.multiply(new BigDecimal("0.02")), bd("0"), bd("0"), 5_000_000), policy);
            if (!decision.approved()) {
                assertThat(decision.checks()).anyMatch(check -> !check.passed());
                assertThat(decision.quantity()).isZero();
                continue;
            }
            BigDecimal perShare = entry.subtract(stop);
            assertThat(perShare.multiply(BigDecimal.valueOf(decision.quantity()))).isLessThanOrEqualTo(
                    policy.capital().multiply(policy.riskPerTradePct()).add(new BigDecimal("0.01")));
            assertThat(decision.positionValue()).isLessThanOrEqualTo(policy.capital().multiply(policy.maxPositionPct()));
            assertThat(decision.quantity()).isLessThanOrEqualTo(50_000);
        }
    }

    @Test
    void deliveryChargesMatchTheComponentTable() {
        ChargeCalculator.Breakdown buy = ChargeCalculator.fill(true, true, bd("10000"), 1, false);
        assertThat(buy.brokerage()).isEqualByComparingTo("0");
        assertThat(buy.stt()).isEqualByComparingTo("10");
        assertThat(buy.exchange()).isEqualByComparingTo("0.3000");
        assertThat(buy.sebi()).isEqualByComparingTo("0.0100");
        assertThat(buy.stamp()).isEqualByComparingTo("1.5000");
        assertThat(buy.dp()).isEqualByComparingTo("0");
        assertThat(buy.total()).isEqualByComparingTo(buy.brokerage().add(buy.stt()).add(buy.exchange()).add(buy.sebi())
                .add(buy.gst()).add(buy.stamp()).add(buy.dp()));
        ChargeCalculator.Breakdown sell = ChargeCalculator.fill(true, false, bd("10000"), 1, true);
        assertThat(sell.dp()).isEqualByComparingTo("17.7000");
        ChargeCalculator.Breakdown intraday = ChargeCalculator.fill(false, true, bd("100000"), 1, true);
        assertThat(intraday.brokerage()).isEqualByComparingTo("20");
        assertThat(intraday.dp()).isEqualByComparingTo("0");
        assertThat(intraday.stt()).isEqualByComparingTo("0");
    }

    private java.util.List<String> reject(TradeProposal proposal, PortfolioState state, MarketContext market) {
        RiskDecision decision = engine.evaluate(proposal, state, market, RiskPolicy.defaults());
        assertThat(decision.approved()).isFalse();
        return decision.checks().stream().filter(check -> !check.passed()).map(CheckResult::code).toList();
    }

    private TradeProposal baseProposal(BigDecimal stop) {
        return new TradeProposal(Style.SWING, bd("100"), stop, bd("120"), "IT", 80);
    }

    private PortfolioState baseState() {
        return PortfolioState.flat(bd("500000"));
    }

    private MarketContext baseMarket() {
        return market(bd("4"), bd("0"), bd("0"), 1_000_000);
    }

    private MarketContext market(BigDecimal atr, BigDecimal cost, BigDecimal slippage, long adv) {
        return new MarketContext(atr, bd("1000000000"), adv, null, now, now, Duration.ofDays(1), cost, slippage);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
