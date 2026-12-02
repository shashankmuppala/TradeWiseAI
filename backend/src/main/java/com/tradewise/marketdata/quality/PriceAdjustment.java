package com.tradewise.marketdata.quality;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/** Raw prices stay raw in the database. This applies corporate-action factors when a caller wants an adjusted series. */
public final class PriceAdjustment {

    private static final int SCALE = 10;

    private PriceAdjustment() {
    }

    /**
     * @param sharesBefore shares held before the action (1 for a split that turns 1 share into many)
     * @param sharesAfter shares held after a split, or the existing shares in a bonus ratio {@code a:b}
     *        where {@code sharesBefore} is the bonus shares {@code a} and {@code sharesAfter} is {@code b}
     */
    public static BigDecimal factor(ActionType type, BigDecimal sharesBefore, BigDecimal sharesAfter) {
        return switch (type) {
            case SPLIT -> sharesBefore.divide(sharesAfter, SCALE, RoundingMode.HALF_UP);
            case BONUS -> sharesAfter.divide(sharesBefore.add(sharesAfter), SCALE, RoundingMode.HALF_UP);
            case DIVIDEND, RIGHTS, MERGER -> BigDecimal.ONE;
        };
    }

    /** Multiplies by every action whose ex-date is after the bar. The ex-date bar itself is already post-action. */
    public static BigDecimal adjust(BigDecimal raw, LocalDate barDate, List<Action> actions) {
        BigDecimal factor = BigDecimal.ONE;
        for (Action action : actions) {
            if (action.exDate().isAfter(barDate)) {
                factor = factor.multiply(action.priceFactor());
            }
        }
        return raw.multiply(factor).setScale(4, RoundingMode.HALF_UP);
    }

    public enum ActionType {
        SPLIT, BONUS, DIVIDEND, RIGHTS, MERGER
    }

    public record Action(ActionType type, LocalDate exDate, BigDecimal priceFactor) {
    }
}
