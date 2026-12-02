package com.tradewise.fundamentals;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Facts are visible only once published. A missing fact is UNAVAILABLE, never zero. */
public final class PointInTimeFundamentals {

    public static final String UNAVAILABLE = "UNAVAILABLE";

    private PointInTimeFundamentals() {
    }

    public record Fact(String symbol, String metric, BigDecimal value, LocalDate periodEnd, Instant publishedAt) {
    }

    public static boolean applies(String sector, String metric) {
        return !("BANK".equals(sector) && "INVENTORY_DAYS".equals(metric));
    }

    public static String value(List<Fact> facts, String symbol, String metric, String sector, Instant asOf) {
        if (!applies(sector, metric)) {
            return UNAVAILABLE;
        }
        return facts.stream()
                .filter(fact -> fact.symbol().equals(symbol) && fact.metric().equals(metric))
                .filter(fact -> !fact.publishedAt().isAfter(asOf))
                .map(fact -> fact.value().toPlainString())
                .findFirst()
                .orElse(UNAVAILABLE);
    }
}
