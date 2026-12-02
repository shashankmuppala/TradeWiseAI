package com.tradewise.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Sizes and accepts or rejects a paper idea. A score cannot override a failed check. */
public final class RiskEngine {

    private static final int SCALE = 8;

    public RiskDecision evaluate(TradeProposal proposal, PortfolioState portfolio, MarketContext market, RiskPolicy policy) {
        List<CheckResult> checks = new ArrayList<>();
        BigDecimal entry = proposal.entry();
        BigDecimal stop = proposal.stop();
        BigDecimal distance = stop == null ? null : entry.subtract(stop).abs();
        boolean longSide = stop == null || stop.compareTo(entry) < 0;

        checks.add(check("RISK_STOP_MISSING", stop != null, stop == null ? "missing" : stop.toPlainString(), "present"));
        checks.add(check("RISK_STOP_SIDE", stop != null && longSide, stop == null ? "missing" : stop.toPlainString(),
                "below entry"));

        BigDecimal minDistance = market.atr() == null ? null : market.atr().multiply(policy.minStopAtr(proposal.style()));
        checks.add(check("RISK_STOP_TOO_TIGHT", distance != null && minDistance != null && distance.compareTo(minDistance) >= 0,
                text(distance), text(minDistance)));

        BigDecimal maxDistance = entry.multiply(policy.maxStopPct(proposal.style()));
        checks.add(check("RISK_STOP_TOO_WIDE", distance != null && distance.compareTo(maxDistance) <= 0, text(distance),
                text(maxDistance)));

        BigDecimal costs = nz(market.costPerShare()).add(nz(market.slippagePerShare()));
        BigDecimal perShare = distance == null ? null : distance.add(costs);
        BigDecimal reward = proposal.target() == null || perShare == null ? null
                : proposal.target().subtract(entry).subtract(costs);
        BigDecimal rewardMultiple = reward == null || perShare.signum() == 0 ? null : reward.divide(perShare, SCALE, RoundingMode.HALF_UP);
        checks.add(check("RISK_MIN_RR", rewardMultiple != null && rewardMultiple.compareTo(policy.minRiskReward(proposal.style())) >= 0,
                text(rewardMultiple), policy.minRiskReward(proposal.style()).toPlainString()));

        BigDecimal atrPct = market.atr() == null || entry.signum() == 0 ? null : market.atr().divide(entry, SCALE, RoundingMode.HALF_UP);
        checks.add(check("RISK_VOLATILITY", atrPct != null && atrPct.compareTo(policy.maxAtrPct(proposal.style())) <= 0,
                text(atrPct), policy.maxAtrPct(proposal.style()).toPlainString()));

        checks.add(check("RISK_LIQUIDITY",
                market.averageTradedValue() != null && market.averageTradedValue().compareTo(policy.minTradedValue(proposal.style())) >= 0,
                text(market.averageTradedValue()), policy.minTradedValue(proposal.style()).toPlainString()));

        Duration age = market.priceTime() == null ? null : Duration.between(market.priceTime(), market.now());
        checks.add(check("RISK_DATA_FRESHNESS", age != null && !age.isNegative() && age.compareTo(market.freshness()) <= 0,
                age == null ? "missing" : age.toString(), market.freshness().toString()));

        boolean nearCircuit = market.circuitLimit() != null && market.circuitLimit().signum() > 0
                && entry.subtract(market.circuitLimit()).abs()
                        .divide(market.circuitLimit(), SCALE, RoundingMode.HALF_UP)
                        .compareTo(new BigDecimal("0.02")) <= 0;
        checks.add(check("RISK_CIRCUIT_PROXIMITY", !nearCircuit, text(market.circuitLimit()), "2% away"));

        checks.add(check("RISK_MAX_POSITIONS", portfolio.openPositions() < policy.maxPositions(proposal.style()),
                Integer.toString(portfolio.openPositions()), Integer.toString(policy.maxPositions(proposal.style()))));
        checks.add(check("RISK_DUPLICATE", !portfolio.duplicateInstrument(), Boolean.toString(portfolio.duplicateInstrument()), "false"));
        checks.add(check("RISK_COOLDOWN", !portfolio.cooldown(), Boolean.toString(portfolio.cooldown()), "false"));

        BigDecimal drawdown = portfolio.peakEquity().signum() == 0 ? BigDecimal.ZERO
                : portfolio.peakEquity().subtract(portfolio.equity()).divide(portfolio.peakEquity(), SCALE, RoundingMode.HALF_UP);
        checks.add(check("RISK_DRAWDOWN_PAUSE", drawdown.compareTo(policy.maxDrawdownPct()) < 0, text(drawdown),
                policy.maxDrawdownPct().toPlainString()));

        boolean dailyLoss = proposal.style() == Style.INTRADAY && portfolio.capital().signum() > 0
                && portfolio.todayLoss().divide(portfolio.capital(), SCALE, RoundingMode.HALF_UP)
                        .compareTo(policy.maxDailyLossPct()) >= 0;
        checks.add(check("RISK_DAILY_LOSS", !dailyLoss, text(portfolio.todayLoss()),
                policy.capital().multiply(policy.maxDailyLossPct()).toPlainString()));

        BigDecimal scale = drawdown.compareTo(policy.drawdownHalveAt()) >= 0 ? new BigDecimal("0.5") : BigDecimal.ONE;
        if (policy.volatilityScaled() && atrPct != null && atrPct.signum() > 0) {
            BigDecimal volScale = policy.targetAtrPct().divide(atrPct, SCALE, RoundingMode.HALF_UP);
            if (volScale.compareTo(new BigDecimal("0.5")) < 0) {
                volScale = new BigDecimal("0.5");
            }
            if (volScale.compareTo(BigDecimal.ONE) > 0) {
                volScale = BigDecimal.ONE;
            }
            scale = scale.multiply(volScale);
        }
        BigDecimal riskAmount = policy.capital().multiply(policy.riskPerTradePct()).multiply(scale);
        int rawQty = perShare == null || perShare.signum() <= 0 ? 0
                : riskAmount.divide(perShare, 0, RoundingMode.FLOOR).intValue();

        int qty = rawQty;
        qty = cap(checks, "RISK_POSITION_CAP", qty, shares(policy.capital().multiply(policy.maxPositionPct()), entry));
        BigDecimal sectorRoom = policy.capital().multiply(policy.maxSectorPct()).subtract(portfolio.sectorExposure());
        qty = cap(checks, "RISK_SECTOR_CAP", qty, shares(sectorRoom, entry));
        qty = cap(checks, "RISK_GROSS_EXPOSURE", qty,
                shares(policy.capital().multiply(policy.maxGrossExposurePct()).subtract(portfolio.grossExposure()), entry));
        qty = cap(checks, "RISK_ADV_CAP", qty, (int) Math.floor(market.averageDailyVolume() * policy.maxPctOfAdv().doubleValue()));
        qty = Math.min(qty, shares(portfolio.cash(), entry));
        qty = Math.max(qty, 0);

        BigDecimal plannedRisk = perShare == null ? BigDecimal.ZERO : perShare.multiply(BigDecimal.valueOf(qty));
        boolean openRiskOk = portfolio.openRisk().add(plannedRisk)
                .compareTo(policy.capital().multiply(policy.maxOpenRiskPct())) <= 0;
        checks.add(check("RISK_OPEN_RISK", openRiskOk, text(portfolio.openRisk().add(plannedRisk)),
                policy.capital().multiply(policy.maxOpenRiskPct()).toPlainString()));

        boolean meaningful = qty >= 1 && plannedRisk.compareTo(policy.minRiskAmount()) >= 0;
        checks.add(check("RISK_MIN_QTY", meaningful, qty + " / " + text(plannedRisk), "1 and " + policy.minRiskAmount()));

        boolean approved = checks.stream().allMatch(CheckResult::passed);
        BigDecimal positionValue = approved ? entry.multiply(BigDecimal.valueOf(qty)) : BigDecimal.ZERO;
        return new RiskDecision(approved, approved ? qty : 0, plannedRisk, positionValue, List.copyOf(checks));
    }

    private static int cap(List<CheckResult> checks, String code, int qty, int limit) {
        int capped = Math.min(qty, Math.max(limit, 0));
        checks.add(new CheckResult(code, limit >= 1, Integer.toString(qty), Integer.toString(limit),
                capped < qty ? capped : null));
        return capped;
    }

    private static int shares(BigDecimal cash, BigDecimal entry) {
        if (entry.signum() <= 0 || cash.signum() <= 0) {
            return 0;
        }
        return cash.divide(entry, 0, RoundingMode.FLOOR).intValue();
    }

    private static CheckResult check(String code, boolean passed, String observed, String limit) {
        return new CheckResult(code, passed, observed, limit, null);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String text(BigDecimal value) {
        return value == null ? "missing" : value.stripTrailingZeros().toPlainString();
    }
}
