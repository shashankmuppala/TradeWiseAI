package com.tradewise.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PatternAndStructureTest {

    @Test
    void hammerIsConfirmedOnlyWhenTheNextCloseClearsItsHigh() {
        List<PriceBar> bars = decline(30);
        int hammer = bars.size();
        bars.add(TechnicalSeriesTest.bar(hammer, 70, 70.6, 64, 70.5, 2000));
        assertThat(names(CandlestickPatterns.detect(bars), "HAMMER")).contains("UNCONFIRMED");

        bars.add(TechnicalSeriesTest.bar(hammer + 1, 70.5, 74, 70, 73, 2000));
        assertThat(latest(CandlestickPatterns.detect(bars), "HAMMER")).isEqualTo("CONFIRMED");

        List<PriceBar> failed = new ArrayList<>(bars.subList(0, hammer + 1));
        failed.add(TechnicalSeriesTest.bar(hammer + 1, 70, 70.5, 66, 67, 2000));
        assertThat(latest(CandlestickPatterns.detect(failed), "HAMMER")).isEqualTo("FAILED");
    }

    @Test
    void aShortLowerShadowIsNotAHammer() {
        List<PriceBar> bars = decline(30);
        int day = bars.size();
        bars.add(TechnicalSeriesTest.bar(day, 70, 71, 68, 70.5, 2000));
        assertThat(names(CandlestickPatterns.detect(bars), "HAMMER")).isEmpty();
    }

    @Test
    void hammerWithoutADeclineIsIgnored() {
        List<PriceBar> bars = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            bars.add(TechnicalSeriesTest.bar(i, 50 + i, 51 + i, 49 + i, 50.8 + i, 1000));
        }
        int day = bars.size();
        bars.add(TechnicalSeriesTest.bar(day, 80, 81, 74, 80.5, 2000));
        assertThat(names(CandlestickPatterns.detect(bars), "HAMMER")).isEmpty();
    }

    @Test
    void shootingStarEngulfingAndStarsFollowTheSameStateRules() {
        List<PriceBar> rise = rise(30);
        int star = rise.size();
        rise.add(TechnicalSeriesTest.bar(star, 80, 86, 79.95, 80.3, 2000));
        rise.add(TechnicalSeriesTest.bar(star + 1, 80, 81, 76, 77, 2000));
        assertThat(latest(CandlestickPatterns.detect(rise), "SHOOTING_STAR")).isEqualTo("CONFIRMED");

        List<PriceBar> engulf = decline(30);
        int day = engulf.size();
        engulf.add(TechnicalSeriesTest.bar(day, 72, 73, 68, 69, 1500));
        engulf.add(TechnicalSeriesTest.bar(day + 1, 68.5, 74, 68, 73.5, 2500));
        engulf.add(TechnicalSeriesTest.bar(day + 2, 73, 75, 72, 74, 2000));
        assertThat(latest(CandlestickPatterns.detect(engulf), "BULLISH_ENGULFING")).isEqualTo("CONFIRMED");
    }

    @Test
    void dojiAfterAnExtendedMoveResolvesWithTheNextClose() {
        List<PriceBar> bars = decline(25);
        int day = bars.size();
        double close = bars.get(day - 1).close();
        bars.add(TechnicalSeriesTest.bar(day, close, close + 2, close - 2, close, 2000));
        bars.add(TechnicalSeriesTest.bar(day + 1, close, close + 1, close - 3, close - 2, 2000));
        assertThat(latest(CandlestickPatterns.detect(bars), "DOJI")).isEqualTo("CONFIRMED");
    }

    @Test
    void marubozuInTrendIsConfirmedImmediately() {
        List<PriceBar> bars = rise(30);
        int day = bars.size();
        bars.add(TechnicalSeriesTest.bar(day, 90, 96, 90, 95.8, 3000));
        assertThat(latest(CandlestickPatterns.detect(bars), "MARUBOZU")).isEqualTo("CONFIRMED");
    }

    @Test
    void morningStarConfirmsOnTheThirdBarAndCanFailTheNextBar() {
        List<PriceBar> bars = decline(30);
        int day = bars.size();
        bars.add(TechnicalSeriesTest.bar(day, 80, 81, 70, 71, 2000));
        bars.add(TechnicalSeriesTest.bar(day + 1, 70, 71, 69, 70.2, 1000));
        bars.add(TechnicalSeriesTest.bar(day + 2, 70, 78, 69.5, 77, 2500));
        assertThat(latest(CandlestickPatterns.detect(bars), "MORNING_STAR")).isEqualTo("CONFIRMED");
        bars.add(TechnicalSeriesTest.bar(day + 3, 77, 77.5, 70, 71, 2000));
        assertThat(latest(CandlestickPatterns.detect(bars), "MORNING_STAR")).isEqualTo("FAILED");
    }

    @Test
    void patternStateAtTDoesNotChangeWhenLaterBarsArrive() {
        List<PriceBar> bars = TechnicalSeriesTest.walk(60);
        List<CandlestickPatterns.Hit> full = CandlestickPatterns.detect(bars);
        for (int t = 25; t < bars.size(); t += 4) {
            List<CandlestickPatterns.Hit> prefix = CandlestickPatterns.detect(bars.subList(0, t + 1));
            assertThat(at(prefix, t)).isEqualTo(at(full, t));
        }
    }

    @Test
    void confirmedSwingsLabelHigherHighsAndFibonacciRetracesTheLastLeg() {
        List<PriceBar> bars = new ArrayList<>();
        double[] highs = {10, 11, 12, 15, 12, 11, 10, 11, 13, 18, 14, 12, 11, 12, 13};
        for (int i = 0; i < highs.length; i++) {
            double high = highs[i];
            bars.add(TechnicalSeriesTest.bar(i, high - 1, high, high - 2, high - 1, 1000));
        }
        List<MarketStructure.Swing> swings = MarketStructure.swings(bars, 3);
        assertThat(swings).anyMatch(swing -> swing.kind().equals("HIGH") && swing.label() != null && swing.label().equals("HH"));
        List<MarketStructure.FibLevel> levels = MarketStructure.fibonacci(swings);
        assertThat(levels).hasSize(3);
        assertThat(levels.get(0).ratio()).isEqualTo("0.382");
    }

    @Test
    void structurePublishedAtTIsStable() {
        List<PriceBar> bars = TechnicalSeriesTest.walk(80);
        MarketStructure.Reading full = MarketStructure.read(bars);
        for (int t = 30; t < bars.size(); t += 5) {
            MarketStructure.Reading prefix = MarketStructure.read(bars.subList(0, t + 1));
            assertThat(swingsAt(prefix, t)).isEqualTo(swingsAt(full, t));
            assertThat(breakoutsAt(prefix, t)).isEqualTo(breakoutsAt(full, t));
        }
    }

    private static List<String> at(List<CandlestickPatterns.Hit> hits, int knownAt) {
        return hits.stream().filter(hit -> hit.knownAt() == knownAt).map(CandlestickPatterns.Hit::toString).sorted().toList();
    }

    private static List<String> swingsAt(MarketStructure.Reading reading, int knownAt) {
        return reading.swings().stream().filter(swing -> swing.knownAt() == knownAt).map(Object::toString).sorted().toList();
    }

    private static List<String> breakoutsAt(MarketStructure.Reading reading, int knownAt) {
        return reading.breakouts().stream().filter(event -> event.knownAt() == knownAt).map(Object::toString).sorted().toList();
    }

    private static List<String> names(List<CandlestickPatterns.Hit> hits, String name) {
        return hits.stream().filter(hit -> hit.name().equals(name)).map(hit -> hit.state().name()).toList();
    }

    private static String latest(List<CandlestickPatterns.Hit> hits, String name) {
        return hits.stream().filter(hit -> hit.name().equals(name))
                .max(java.util.Comparator.comparingInt(CandlestickPatterns.Hit::knownAt))
                .map(hit -> hit.state().name()).orElse(null);
    }

    private static List<PriceBar> decline(int count) {
        List<PriceBar> bars = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double close = 100 - i;
            bars.add(TechnicalSeriesTest.bar(i, close + 0.8, close + 0.8, close, close, 1000));
        }
        return bars;
    }

    private static List<PriceBar> rise(int count) {
        List<PriceBar> bars = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double close = 50 + i;
            bars.add(TechnicalSeriesTest.bar(i, close - 0.8, close, close - 0.8, close, 1000));
        }
        return bars;
    }
}
