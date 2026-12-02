package com.tradewise.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

public class TechnicalSeriesTest {

    @Test
    void smaMatchesTheHandAverage() {
        List<PriceBar> bars = closes(1, 2, 3, 4, 5);
        double[] sma = TechnicalSeries.sma(bars, 3);
        assertThat(sma[0]).isNaN();
        assertThat(sma[1]).isNaN();
        assertThat(sma[2]).isEqualTo(2);
        assertThat(sma[3]).isEqualTo(3);
        assertThat(sma[4]).isEqualTo(4);
    }

    @Test
    void rsiMatchesAnIndependentMmaRecurrence() {
        // ta4j 0.22 seeds Wilder MMA with the first stable input (not an SMA of the first period).
        double[] closes = {10, 12, 11, 13, 12, 14};
        double[] rsi = TechnicalSeries.rsi(this.closes(closes), 3);
        double[] expected = mmaRsi(closes, 3);
        for (int i = 0; i < closes.length; i++) {
            assertThat(bits(rsi[i])).isEqualTo(bits(expected[i]));
        }
    }

    @Test
    void flatPricesKeepRsiInsideItsRange() {
        double[] rsi = TechnicalSeries.rsi(closes(repeat(40, 50)), 14);
        Double defined = null;
        for (double value : rsi) {
            if (Double.isNaN(value)) {
                continue;
            }
            assertThat(value).isBetween(0.0, 100.0);
            if (defined == null) {
                defined = value;
            }
            assertThat(value).isCloseTo(defined, within(1e-9));
        }
        assertThat(defined).isNotNull();
    }

    @Test
    void zeroVolumeDoesNotMoveAnchoredVwap() {
        List<PriceBar> bars = List.of(bar(0, 10, 12, 8, 10, 100), bar(1, 10, 10, 10, 10, 0), bar(2, 20, 22, 18, 20, 100));
        double[] vwap = TechnicalSeries.anchoredVwap(bars);
        assertThat(vwap[1]).isEqualTo(vwap[0]);
        assertThat(vwap[2]).isGreaterThan(vwap[1]);
    }

    @Test
    void relativeStrengthIsTheRatioOfLookbackReturns() {
        List<PriceBar> symbol = closes(100, 100, 110);
        List<PriceBar> benchmark = closes(100, 100, 100);
        assertThat(TechnicalSeries.relativeStrength(symbol, benchmark, 2)[2]).isCloseTo(1.1, within(1e-9));
    }

    @Test
    void everyIndicatorAtTIgnoresBarsAfterT() {
        List<PriceBar> bars = walk(80);
        double[] fullSma = TechnicalSeries.sma(bars, 20);
        double[] fullEma = TechnicalSeries.ema(bars, 20);
        double[] fullRsi = TechnicalSeries.rsi(bars, 14);
        double[] fullAtr = TechnicalSeries.atr(bars, 14);
        double[] fullAdx = TechnicalSeries.adx(bars, 14).adx();
        double[] fullVwap = TechnicalSeries.anchoredVwap(bars);
        TechnicalSeries.Macd fullMacd = TechnicalSeries.macd(bars);
        TechnicalSeries.Bands fullBands = TechnicalSeries.bollinger(bars);
        for (int t = 20; t < bars.size(); t += 5) {
            List<PriceBar> prefix = bars.subList(0, t + 1);
            assertThat(bits(TechnicalSeries.sma(prefix, 20)[t])).isEqualTo(bits(fullSma[t]));
            assertThat(bits(TechnicalSeries.ema(prefix, 20)[t])).isEqualTo(bits(fullEma[t]));
            assertThat(bits(TechnicalSeries.rsi(prefix, 14)[t])).isEqualTo(bits(fullRsi[t]));
            assertThat(bits(TechnicalSeries.atr(prefix, 14)[t])).isEqualTo(bits(fullAtr[t]));
            assertThat(bits(TechnicalSeries.adx(prefix, 14).adx()[t])).isEqualTo(bits(fullAdx[t]));
            assertThat(bits(TechnicalSeries.anchoredVwap(prefix)[t])).isEqualTo(bits(fullVwap[t]));
            assertThat(bits(TechnicalSeries.macd(prefix).line()[t])).isEqualTo(bits(fullMacd.line()[t]));
            assertThat(bits(TechnicalSeries.bollinger(prefix).upper()[t])).isEqualTo(bits(fullBands.upper()[t]));
        }
    }

    @Test
    void fiftyDailySeriesFinishInsideFiveSeconds() {
        List<List<PriceBar>> universe = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            universe.add(walk(1260, i));
        }
        long started = System.nanoTime();
        for (List<PriceBar> bars : universe) {
            TechnicalSeries.rsi(bars, 14);
            TechnicalSeries.macd(bars);
            TechnicalSeries.atr(bars, 14);
            MarketStructure.read(bars);
            CandlestickPatterns.detect(bars);
        }
        assertThat((System.nanoTime() - started) / 1_000_000_000.0).isLessThan(5);
    }

    private static double[] mmaRsi(double[] closes, int period) {
        double[] rsi = new double[closes.length];
        double gain = Double.NaN;
        double loss = Double.NaN;
        for (int i = 0; i < closes.length; i++) {
            if (i < period) {
                rsi[i] = Double.NaN;
                continue;
            }
            double change = closes[i] - closes[i - 1];
            double up = Math.max(change, 0);
            double down = Math.max(-change, 0);
            if (Double.isNaN(gain)) {
                gain = up;
                loss = down;
            } else {
                gain = gain + (up - gain) / period;
                loss = loss + (down - loss) / period;
            }
            if (gain == 0 && loss == 0) {
                rsi[i] = 0;
            } else if (loss == 0) {
                rsi[i] = 100;
            } else {
                rsi[i] = 100 - (100 / (1 + gain / loss));
            }
        }
        return rsi;
    }

    private static long bits(double value) {
        return Double.doubleToLongBits(value);
    }

    private static List<PriceBar> closes(double... closes) {
        List<PriceBar> bars = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            bars.add(bar(i, closes[i], closes[i], closes[i], closes[i], 1000));
        }
        return bars;
    }

    private static double[] repeat(int count, double value) {
        double[] values = new double[count];
        java.util.Arrays.fill(values, value);
        return values;
    }

    public static List<PriceBar> walk(int count) {
        return walk(count, 1);
    }

    public static List<PriceBar> walk(int count, int seed) {
        List<PriceBar> bars = new ArrayList<>();
        double price = 100;
        for (int i = 0; i < count; i++) {
            double move = ((seed * 17 + i * 13) % 7) - 3;
            double close = Math.max(1, price + move);
            bars.add(bar(i, price, Math.max(price, close) + 1, Math.min(price, close) - 1, close, 1000 + (i % 5) * 100L));
            price = close;
        }
        return bars;
    }

    public static PriceBar bar(int day, double open, double high, double low, double close, double volume) {
        return new PriceBar(Instant.parse("2020-01-01T03:30:00Z").plus(Duration.ofDays(day)), open, high, low, close, volume);
    }
}
