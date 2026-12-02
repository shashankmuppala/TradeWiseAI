package com.tradewise.strategy;

import com.tradewise.analysis.CandlestickPatterns;
import com.tradewise.analysis.PriceBar;
import com.tradewise.analysis.TechnicalSeries;
import com.tradewise.risk.MarketContext;
import com.tradewise.risk.RiskDecision;
import com.tradewise.risk.RiskEngine;
import com.tradewise.risk.Style;
import com.tradewise.risk.TradeProposal;
import com.tradewise.strategy.ScanRequest.Signal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Swing and long-term evaluation. Intraday setups stay deferred; the time-window reason is still recognised. */
public final class StrategyEvaluator {

    public static final String TECHNICAL_ONLY = "TECHNICAL_ONLY_NO_FUNDAMENTALS";

    private static final RiskEngine RISK = new RiskEngine();

    private StrategyEvaluator() {
    }

    public static Evaluation evaluate(ScanRequest request) {
        String blocked = precheck(request);
        if (blocked != null) {
            return result(request, "NO_TRADE", null, null, null, null, 0, List.of(blocked), null);
        }
        Signal signal = request.signal() != null ? request.signal() : detect(request.bars());
        if (signal == Signal.UNCONFIRMED) {
            return result(request, "NO_TRADE", null, null, null, null, 0, List.of("UNCONFIRMED_SIGNAL"), null);
        }
        if (signal != Signal.CONFIRMED) {
            return result(request, "NO_TRADE", null, null, null, null, 0, List.of("NO_SETUP"), null);
        }
        PriceBar last = request.bars().getLast();
        BigDecimal atr = request.atrOverride() != null ? request.atrOverride() : atr(request.bars());
        if (atr == null) {
            return result(request, "NO_TRADE", null, null, null, null, 0, List.of("DATA_GAP"), null);
        }
        BigDecimal entry = money(last.close());
        BigDecimal stop = money(last.close() - atr.doubleValue() * 1.5);
        BigDecimal riskPerShare = entry.subtract(stop);
        if (riskPerShare.signum() <= 0) {
            return result(request, "NO_TRADE", null, null, null, null, 0, List.of("NO_SETUP"), null);
        }
        BigDecimal target = money(entry.doubleValue() + riskPerShare.doubleValue() * 3);
        if (request.resistance() != null && request.resistance().compareTo(entry) > 0) {
            BigDecimal room = request.resistance().subtract(entry).divide(riskPerShare, 4, RoundingMode.HALF_UP);
            if (room.compareTo(request.policy().minRiskReward(request.style())) < 0) {
                return result(request, "NO_TRADE", "PULLBACK", entry, stop, request.resistance(), 0,
                        List.of("TARGET_BLOCKED"), null);
            }
            if (request.resistance().compareTo(target) < 0) {
                target = request.resistance();
            }
        }
        int score = "TECHNICAL_ONLY".equals(request.mode()) ? 60 : 70;
        if (score < request.minScore()) {
            return result(request, "NO_TRADE", "PULLBACK", entry, stop, target, score, List.of("LOW_SCORE"), null);
        }
        MarketContext market = new MarketContext(atr, request.tradedValue(), 5_000_000, null,
                last.time(), request.asOf() == null ? last.time() : request.asOf(), Duration.ofDays(5),
                BigDecimal.ZERO, BigDecimal.ZERO);
        TradeProposal proposal = new TradeProposal(request.style(), entry, stop, target, "UNKNOWN", score);
        RiskDecision risk = RISK.evaluate(proposal, request.portfolio(), market, request.policy());
        if (!risk.approved()) {
            List<String> codes = risk.checks().stream().filter(check -> !check.passed()).map(check -> check.code()).toList();
            return result(request, "NO_TRADE", "PULLBACK", entry, stop, target, score, codes, risk);
        }
        List<String> reasons = "TECHNICAL_ONLY".equals(request.mode()) ? List.of(TECHNICAL_ONLY) : List.of();
        return result(request, "BUY", request.style() == Style.LONG_TERM ? "ACCUMULATION" : "PULLBACK", entry, stop,
                target, score, reasons, risk);
    }

    private static String precheck(ScanRequest request) {
        if (request.providerDown() || request.bars().isEmpty()) {
            return "PROVIDER_UNAVAILABLE";
        }
        if (request.bars().size() < 30) {
            return "DATA_GAP";
        }
        Instant last = request.bars().getLast().time();
        if (request.asOf() != null && last.isBefore(request.asOf().minus(Duration.ofDays(5)))) {
            return "DATA_STALE";
        }
        if (request.qualityBlocked()) {
            return "DATA_QUALITY_BLOCK";
        }
        if (!request.regimeFavourable()) {
            return "MARKET_REGIME";
        }
        double close = request.bars().getLast().close();
        if (close < 50) {
            return "FILTER_PRICE";
        }
        BigDecimal atr = request.atrOverride() != null ? request.atrOverride() : atr(request.bars());
        if (atr != null && close > 0) {
            BigDecimal atrPct = atr.divide(BigDecimal.valueOf(close), 6, RoundingMode.HALF_UP);
            if (atrPct.compareTo(new BigDecimal("0.01")) < 0 || atrPct.compareTo(request.policy().maxAtrPct(request.style())) > 0) {
                return "FILTER_VOLATILITY";
            }
        }
        if (request.tradedValue().compareTo(request.policy().minTradedValue(request.style())) < 0) {
            return "FILTER_LIQUIDITY";
        }
        if (request.eventRisk()) {
            return "EVENT_RISK";
        }
        if (request.style() == Style.INTRADAY && request.outsideWindow()) {
            return "OUTSIDE_TIME_WINDOW";
        }
        if (request.style() == Style.LONG_TERM && "FUNDAMENTAL".equals(request.mode())) {
            if (!request.fundamentalsPresent()) {
                return "FUNDAMENTALS_UNAVAILABLE";
            }
            if (!request.fundamentalsPass()) {
                return "FUNDAMENTALS_FAIL";
            }
        }
        return null;
    }

    private static Signal detect(List<PriceBar> bars) {
        boolean confirmed = false;
        boolean unconfirmed = false;
        for (CandlestickPatterns.Hit hit : CandlestickPatterns.detect(bars)) {
            if (!"BULLISH".equals(hit.direction())) {
                continue;
            }
            if (hit.state() == CandlestickPatterns.State.CONFIRMED) {
                confirmed = true;
            } else if (hit.state() == CandlestickPatterns.State.UNCONFIRMED) {
                unconfirmed = true;
            }
        }
        if (confirmed) {
            return Signal.CONFIRMED;
        }
        if (unconfirmed) {
            return Signal.UNCONFIRMED;
        }
        return Signal.NONE;
    }

    private static BigDecimal atr(List<PriceBar> bars) {
        double[] values = TechnicalSeries.atr(bars, 14);
        double last = values[values.length - 1];
        return Double.isFinite(last) && last > 0 ? BigDecimal.valueOf(last) : null;
    }

    private static Evaluation result(ScanRequest request, String decision, String setup, BigDecimal entry,
            BigDecimal stop, BigDecimal target, int score, List<String> reasons, RiskDecision risk) {
        double last = request.bars().isEmpty() ? 0 : request.bars().getLast().close();
        String raw = decision + "|" + setup + "|" + entry + "|" + stop + "|" + target + "|" + score + "|"
                + String.join(",", reasons) + "|" + request.bars().size() + "|" + last;
        return new Evaluation(decision, setup, entry, stop, target, score, List.copyOf(reasons), sha256(raw), risk);
    }

    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }

    private static String sha256(String raw) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
