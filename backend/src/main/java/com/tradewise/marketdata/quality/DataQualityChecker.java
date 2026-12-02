package com.tradewise.marketdata.quality;

import com.tradewise.common.ClockPort;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.Segment;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Checks one instrument's bars. It reports problems; it never rewrites the bars. */
public final class DataQualityChecker {

    private static final BigDecimal TWENTY_PERCENT = new BigDecimal("0.20");
    private static final BigDecimal GAP_BLOCK_FRACTION = new BigDecimal("0.02");
    private static final List<BigDecimal> SPLIT_RATIOS = List.of(
            new BigDecimal("0.10"), new BigDecimal("0.20"), new BigDecimal("0.25"),
            new BigDecimal("0.50"), new BigDecimal("0.67"), new BigDecimal("0.75"), new BigDecimal("0.80"));

    public enum IssueType {
        GAP, DUPLICATE, OHLC_INCONSISTENT, ZERO_VOLUME, OUTLIER_RETURN, UNADJUSTED_SPLIT, OUTSIDE_SESSION
    }

    public enum Severity {
        INFO, WARN, BLOCK
    }

    public record Bar(Instant openTime, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
            long volume) {
    }

    public record Issue(IssueType type, Severity severity, Instant barTime, String detail) {
    }

    public List<Issue> check(Segment segment, Interval interval, List<Bar> bars, Set<LocalDate> tradingDays,
            Set<LocalDate> actionDates) {
        List<Bar> ordered = bars.stream().sorted(Comparator.comparing(Bar::openTime)).toList();
        List<Issue> issues = new ArrayList<>();
        Map<Instant, Bar> firstByTime = new HashMap<>();
        for (Bar bar : ordered) {
            checkOhlc(bar, issues);
            checkSession(interval, bar, tradingDays, issues);
            if (segment == Segment.EQ && bar.volume() == 0) {
                issues.add(new Issue(IssueType.ZERO_VOLUME, Severity.WARN, bar.openTime(), "Volume is 0"));
            }
            Bar earlier = firstByTime.putIfAbsent(bar.openTime(), bar);
            if (earlier != null && !sameValues(earlier, bar)) {
                issues.add(new Issue(IssueType.DUPLICATE, Severity.WARN, bar.openTime(),
                        "Same bar time with different values"));
            }
        }
        List<Bar> unique = firstByTime.values().stream().sorted(Comparator.comparing(Bar::openTime)).toList();
        checkReturns(unique, actionDates, issues);
        if (interval == Interval.ONE_DAY && !tradingDays.isEmpty() && !unique.isEmpty()) {
            checkGaps(unique, tradingDays, issues);
        }
        return List.copyOf(issues);
    }

    private static void checkOhlc(Bar bar, List<Issue> issues) {
        boolean positive = bar.open().signum() > 0 && bar.high().signum() > 0 && bar.low().signum() > 0
                && bar.close().signum() > 0;
        BigDecimal bodyLow = bar.open().min(bar.close());
        BigDecimal bodyHigh = bar.open().max(bar.close());
        if (!positive || bar.low().compareTo(bodyLow) > 0 || bar.high().compareTo(bodyHigh) < 0) {
            issues.add(new Issue(IssueType.OHLC_INCONSISTENT, Severity.BLOCK, bar.openTime(),
                    "OHLC is inconsistent or non-positive"));
        }
    }

    private static void checkSession(Interval interval, Bar bar, Set<LocalDate> tradingDays, List<Issue> issues) {
        if (interval != Interval.ONE_DAY || tradingDays.isEmpty()) {
            return;
        }
        LocalDate date = LocalDate.ofInstant(bar.openTime(), ClockPort.MARKET_ZONE);
        if (!tradingDays.contains(date)) {
            issues.add(new Issue(IssueType.OUTSIDE_SESSION, Severity.BLOCK, bar.openTime(),
                    date + " is not a trading day"));
        }
    }

    private static void checkReturns(List<Bar> bars, Set<LocalDate> actionDates, List<Issue> issues) {
        for (int i = 1; i < bars.size(); i++) {
            Bar previous = bars.get(i - 1);
            Bar bar = bars.get(i);
            if (previous.close().signum() == 0) {
                continue;
            }
            LocalDate date = LocalDate.ofInstant(bar.openTime(), ClockPort.MARKET_ZONE);
            BigDecimal change = bar.close().subtract(previous.close()).abs()
                    .divide(previous.close(), 6, RoundingMode.HALF_UP);
            BigDecimal ratio = bar.close().divide(previous.close(), 2, RoundingMode.HALF_UP);
            boolean knownAction = actionDates.contains(date);
            if (!knownAction && looksLikeSplit(ratio)) {
                issues.add(new Issue(IssueType.UNADJUSTED_SPLIT, Severity.BLOCK, bar.openTime(),
                        "Close ratio " + ratio + " matches a split or bonus and no corporate action is recorded"));
            }
            BigDecimal threshold = TWENTY_PERCENT.max(atrThreshold(bars, i));
            if (!knownAction && change.compareTo(threshold) > 0) {
                issues.add(new Issue(IssueType.OUTLIER_RETURN, Severity.BLOCK, bar.openTime(),
                        "Return " + change + " exceeds " + threshold));
            }
        }
    }

    private static boolean looksLikeSplit(BigDecimal ratio) {
        return SPLIT_RATIOS.stream().anyMatch(candidate -> candidate.subtract(ratio).abs()
                .compareTo(new BigDecimal("0.02")) <= 0);
    }

    /** 8 × ATR% over the previous 14 bars, or zero when there is not enough history. */
    private static BigDecimal atrThreshold(List<Bar> bars, int index) {
        int from = index - 14;
        if (from < 1) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = from; i < index; i++) {
            Bar bar = bars.get(i);
            BigDecimal previousClose = bars.get(i - 1).close();
            BigDecimal range = bar.high().subtract(bar.low())
                    .max(bar.high().subtract(previousClose).abs())
                    .max(bar.low().subtract(previousClose).abs());
            sum = sum.add(range);
        }
        BigDecimal atr = sum.divide(new BigDecimal("14"), 6, RoundingMode.HALF_UP);
        BigDecimal atrPercent = atr.divide(bars.get(index - 1).close(), 6, RoundingMode.HALF_UP);
        return atrPercent.multiply(new BigDecimal("8"));
    }

    private static void checkGaps(List<Bar> bars, Set<LocalDate> tradingDays, List<Issue> issues) {
        LocalDate first = LocalDate.ofInstant(bars.getFirst().openTime(), ClockPort.MARKET_ZONE);
        LocalDate last = LocalDate.ofInstant(bars.getLast().openTime(), ClockPort.MARKET_ZONE);
        Set<LocalDate> present = bars.stream()
                .map(bar -> LocalDate.ofInstant(bar.openTime(), ClockPort.MARKET_ZONE))
                .collect(java.util.stream.Collectors.toSet());
        List<LocalDate> expected = tradingDays.stream().filter(day -> !day.isBefore(first) && !day.isAfter(last))
                .sorted().toList();
        List<LocalDate> missing = expected.stream().filter(day -> !present.contains(day)).toList();
        if (expected.isEmpty() || missing.isEmpty()) {
            return;
        }
        Severity severity = BigDecimal.valueOf(missing.size())
                .divide(BigDecimal.valueOf(expected.size()), 4, RoundingMode.HALF_UP)
                .compareTo(GAP_BLOCK_FRACTION) > 0 ? Severity.BLOCK : Severity.WARN;
        for (LocalDate day : missing) {
            issues.add(new Issue(IssueType.GAP, severity, day.atStartOfDay(ClockPort.MARKET_ZONE).toInstant(),
                    "No daily bar"));
        }
    }

    private static boolean sameValues(Bar left, Bar right) {
        return left.open().compareTo(right.open()) == 0 && left.high().compareTo(right.high()) == 0
                && left.low().compareTo(right.low()) == 0 && left.close().compareTo(right.close()) == 0
                && left.volume() == right.volume();
    }
}
