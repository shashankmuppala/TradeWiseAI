package com.tradewise.analysis;

import java.time.Duration;
import java.util.List;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.adx.ADXIndicator;
import org.ta4j.core.indicators.adx.MinusDIIndicator;
import org.ta4j.core.indicators.adx.PlusDIIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsLowerIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsMiddleIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsUpperIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;

/** Causal indicators. The value at index t depends only on bars 0..t. */
public final class TechnicalSeries {

    private TechnicalSeries() {
    }

    public static double[] sma(List<PriceBar> bars, int period) {
        BarSeries series = series(bars);
        return values(new SMAIndicator(new ClosePriceIndicator(series), period), bars.size());
    }

    public static double[] ema(List<PriceBar> bars, int period) {
        BarSeries series = series(bars);
        return values(new EMAIndicator(new ClosePriceIndicator(series), period), bars.size());
    }

    public static double[] rsi(List<PriceBar> bars, int period) {
        BarSeries series = series(bars);
        return values(new RSIIndicator(new ClosePriceIndicator(series), period), bars.size());
    }

    public static Macd macd(List<PriceBar> bars) {
        BarSeries series = series(bars);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        MACDIndicator macd = new MACDIndicator(close, 12, 26);
        EMAIndicator signal = new EMAIndicator(macd, 9);
        double[] line = values(macd, bars.size());
        double[] sig = values(signal, bars.size());
        double[] histogram = new double[bars.size()];
        for (int i = 0; i < histogram.length; i++) {
            histogram[i] = (Double.isNaN(line[i]) || Double.isNaN(sig[i])) ? Double.NaN : line[i] - sig[i];
        }
        return new Macd(line, sig, histogram);
    }

    public static Bands bollinger(List<PriceBar> bars) {
        BarSeries series = series(bars);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator sma = new SMAIndicator(close, 20);
        var middle = new BollingerBandsMiddleIndicator(sma);
        var upper = new BollingerBandsUpperIndicator(middle, close, series.numFactory().numOf(2));
        var lower = new BollingerBandsLowerIndicator(middle, close, series.numFactory().numOf(2));
        return new Bands(values(middle, bars.size()), values(upper, bars.size()), values(lower, bars.size()));
    }

    public static double[] atr(List<PriceBar> bars, int period) {
        return values(new ATRIndicator(series(bars), period), bars.size());
    }

    public static Adx adx(List<PriceBar> bars, int period) {
        BarSeries series = series(bars);
        return new Adx(values(new ADXIndicator(series, period), bars.size()),
                values(new PlusDIIndicator(series, period), bars.size()),
                values(new MinusDIIndicator(series, period), bars.size()));
    }

    /** Cumulative typical-price VWAP from the first bar. A zero-volume bar does not move it. */
    public static double[] anchoredVwap(List<PriceBar> bars) {
        double[] vwap = new double[bars.size()];
        double traded = 0;
        double weighted = 0;
        for (int i = 0; i < bars.size(); i++) {
            PriceBar bar = bars.get(i);
            if (bar.volume() > 0) {
                traded += bar.volume();
                weighted += bar.volume() * (bar.high() + bar.low() + bar.close()) / 3.0;
            }
            vwap[i] = traded == 0 ? Double.NaN : weighted / traded;
        }
        return vwap;
    }

    public static double[] relativeVolume(List<PriceBar> bars, int period) {
        BarSeries series = series(bars);
        double[] average = values(new SMAIndicator(new VolumeIndicator(series), period), bars.size());
        double[] relative = new double[bars.size()];
        for (int i = 0; i < bars.size(); i++) {
            relative[i] = average[i] == 0 || Double.isNaN(average[i]) ? Double.NaN : bars.get(i).volume() / average[i];
        }
        return relative;
    }

    /** Ratio of lookback returns, symbol over benchmark. Bars must share timestamps by index. */
    public static double[] relativeStrength(List<PriceBar> bars, List<PriceBar> benchmark, int lookback) {
        double[] strength = new double[bars.size()];
        for (int i = 0; i < bars.size(); i++) {
            if (benchmark == null || i < lookback || i >= benchmark.size()
                    || !Double.isFinite(benchmark.get(i).close()) || !Double.isFinite(benchmark.get(i - lookback).close())
                    || benchmark.get(i - lookback).close() == 0 || bars.get(i - lookback).close() == 0) {
                strength[i] = Double.NaN;
                continue;
            }
            double symbolReturn = bars.get(i).close() / bars.get(i - lookback).close();
            double benchmarkReturn = benchmark.get(i).close() / benchmark.get(i - lookback).close();
            strength[i] = benchmarkReturn == 0 ? Double.NaN : symbolReturn / benchmarkReturn;
        }
        return strength;
    }

    public static BarSeries series(List<PriceBar> bars) {
        BarSeries series = new BaseBarSeriesBuilder().withName("bars").build();
        for (PriceBar bar : bars) {
            series.addBar(series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(bar.time())
                    .openPrice(bar.open())
                    .highPrice(bar.high())
                    .lowPrice(bar.low())
                    .closePrice(bar.close())
                    .volume(bar.volume())
                    .build());
        }
        return series;
    }

    private static double[] values(Indicator<Num> indicator, int size) {
        double[] values = new double[size];
        int unstable = indicator.getCountOfUnstableBars();
        for (int i = 0; i < size; i++) {
            if (i < unstable) {
                values[i] = Double.NaN;
                continue;
            }
            try {
                double value = indicator.getValue(i).doubleValue();
                values[i] = Double.isFinite(value) ? value : Double.NaN;
            } catch (RuntimeException e) {
                values[i] = Double.NaN;
            }
        }
        return values;
    }

    public record Macd(double[] line, double[] signal, double[] histogram) {
    }

    public record Bands(double[] middle, double[] upper, double[] lower) {
    }

    public record Adx(double[] adx, double[] plusDi, double[] minusDi) {
    }
}
