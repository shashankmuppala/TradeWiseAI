package com.tradewise.risk;

import java.math.BigDecimal;

public record PortfolioState(BigDecimal capital, BigDecimal cash, BigDecimal peakEquity, BigDecimal equity,
        BigDecimal todayLoss, int openPositions, boolean cooldown, boolean duplicateInstrument, BigDecimal openRisk,
        BigDecimal sectorExposure, BigDecimal grossExposure) {

    public static PortfolioState flat(BigDecimal capital) {
        return new PortfolioState(capital, capital, capital, capital, BigDecimal.ZERO, 0, false, false, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public PortfolioState withSector(BigDecimal sectorExposure) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withGross(BigDecimal grossExposure) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withOpenRisk(BigDecimal openRisk) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withPositions(int openPositions) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withLoss(BigDecimal todayLoss) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withEquity(BigDecimal equity) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withCooldown() {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, true, duplicateInstrument,
                openRisk, sectorExposure, grossExposure);
    }

    public PortfolioState withDuplicate() {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown, true, openRisk,
                sectorExposure, grossExposure);
    }

    public PortfolioState withCash(BigDecimal cash) {
        return new PortfolioState(capital, cash, peakEquity, equity, todayLoss, openPositions, cooldown,
                duplicateInstrument, openRisk, sectorExposure, grossExposure);
    }
}
