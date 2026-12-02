package com.tradewise.marketdata.quality;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.common.ClockPort;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.Segment;
import com.tradewise.marketdata.quality.DataQualityChecker.Bar;
import com.tradewise.marketdata.quality.DataQualityChecker.IssueType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class DataQualityCheckerTest {

    private final DataQualityChecker checker = new DataQualityChecker();

    @Test
    void flagsEachProblemKindFromACraftedSeries() {
        LocalDate start = LocalDate.of(2024, 1, 1);
        List<LocalDate> days = start.datesUntil(start.plusDays(20)).filter(day -> day.getDayOfWeek().getValue() <= 5)
                .limit(10).toList();
        List<Bar> bars = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            if (i == 3) {
                continue;
            }
            BigDecimal close = new BigDecimal(i == 8 ? "50" : "100");
            bars.add(bar(days.get(i), close, i == 5 ? 0 : 1000));
        }
        bars.add(new Bar(at(days.get(1)), new BigDecimal("100"), new BigDecimal("90"), new BigDecimal("90"),
                new BigDecimal("100"), 1000));
        bars.add(bar(days.get(1), new BigDecimal("110"), 1000));
        bars.add(bar(LocalDate.of(2024, 1, 26), new BigDecimal("100"), 1000));

        var types = checker.check(Segment.EQ, Interval.ONE_DAY, bars, Set.copyOf(days), Set.of()).stream()
                .map(issue -> issue.type()).collect(Collectors.toSet());

        assertThat(types).contains(IssueType.GAP, IssueType.OHLC_INCONSISTENT, IssueType.DUPLICATE,
                IssueType.ZERO_VOLUME, IssueType.OUTLIER_RETURN, IssueType.UNADJUSTED_SPLIT,
                IssueType.OUTSIDE_SESSION);
    }

    @Test
    void aSingleGapInALongSeriesIsAWarningAndIndexVolumeIsIgnored() {
        LocalDate start = LocalDate.of(2024, 1, 1);
        List<LocalDate> days = start.datesUntil(start.plusDays(200)).limit(100).toList();
        List<Bar> bars = new ArrayList<>();
        for (int i = 1; i < days.size(); i++) {
            bars.add(bar(days.get(i), new BigDecimal("100"), 0));
        }

        var issues = checker.check(Segment.INDEX, Interval.ONE_DAY, bars, Set.copyOf(days), Set.of());

        assertThat(issues).allSatisfy(issue -> assertThat(issue.type()).isEqualTo(IssueType.GAP));
        assertThat(issues).allSatisfy(issue -> assertThat(issue.severity())
                .isEqualTo(DataQualityChecker.Severity.WARN));
    }

    private static Bar bar(LocalDate date, BigDecimal close, long volume) {
        return new Bar(at(date), close, close, close, close, volume);
    }

    private static java.time.Instant at(LocalDate date) {
        return date.atStartOfDay(ClockPort.MARKET_ZONE).toInstant();
    }
}
