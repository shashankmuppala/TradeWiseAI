package com.tradewise.strategy;

import com.tradewise.analysis.PriceBar;
import com.tradewise.risk.PortfolioState;
import com.tradewise.risk.RiskPolicy;
import com.tradewise.risk.Style;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ScanRequest(Style style, String mode, List<PriceBar> bars, Instant asOf, boolean qualityBlocked,
        boolean providerDown, boolean regimeFavourable, BigDecimal tradedValue, boolean eventRisk,
        boolean fundamentalsPresent, boolean fundamentalsPass, int minScore, BigDecimal resistance,
        BigDecimal atrOverride, Signal signal, boolean outsideWindow, PortfolioState portfolio, RiskPolicy policy) {

    public enum Signal {
        NONE, UNCONFIRMED, CONFIRMED
    }

    public static ScanRequest technical(Style style, List<PriceBar> bars) {
        RiskPolicy policy = RiskPolicy.defaults();
        return new ScanRequest(style, "TECHNICAL_ONLY", bars, null, false, false, true, new BigDecimal("1000000000"),
                false, false, false, 60, null, null, null, false, PortfolioState.flat(policy.capital()), policy);
    }

    public ScanRequest withStyle(Style style) {
        return new ScanRequest(style, mode, bars, asOf, qualityBlocked, providerDown, regimeFavourable, tradedValue,
                eventRisk, fundamentalsPresent, fundamentalsPass, minScore, resistance, atrOverride, signal, outsideWindow,
                portfolio, policy);
    }

    public ScanRequest withSignal(Signal signal) {
        return new ScanRequest(style, mode, bars, asOf, qualityBlocked, providerDown, regimeFavourable, tradedValue,
                eventRisk, fundamentalsPresent, fundamentalsPass, minScore, resistance, atrOverride, signal, outsideWindow,
                portfolio, policy);
    }

    public ScanRequest with(Instant asOf, boolean qualityBlocked, boolean providerDown, boolean regimeFavourable,
            BigDecimal tradedValue, boolean eventRisk, String mode, boolean fundamentalsPresent, boolean fundamentalsPass,
            int minScore, BigDecimal resistance, BigDecimal atrOverride, boolean outsideWindow, PortfolioState portfolio) {
        return new ScanRequest(style, mode, bars, asOf, qualityBlocked, providerDown, regimeFavourable, tradedValue,
                eventRisk, fundamentalsPresent, fundamentalsPass, minScore, resistance, atrOverride, signal, outsideWindow,
                portfolio, policy);
    }
}
