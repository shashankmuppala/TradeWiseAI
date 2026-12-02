package com.tradewise.analysis;

import java.util.ArrayList;
import java.util.List;

/** Eight candlestick patterns. A hit is published at the bar that makes its state knowable, and is not rewritten. */
public final class CandlestickPatterns {

    private CandlestickPatterns() {
    }

    public enum State {
        UNCONFIRMED, CONFIRMED, FAILED
    }

    public record Hit(String name, int patternIndex, int knownAt, State state, String direction) {
    }

    public static List<Hit> detect(List<PriceBar> bars) {
        double[] atr = TechnicalSeries.atr(bars, 14);
        double[] ema20 = TechnicalSeries.ema(bars, 20);
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < bars.size(); i++) {
            if (!tradable(bars.get(i), atr, i)) {
                continue;
            }
            PriceBar bar = bars.get(i);
            if (hammer(bar) && declining(bars, ema20, i)) {
                resolve(hits, "HAMMER", i, bars, "BULLISH", bars.get(Math.min(i + 1, bars.size() - 1)).close() > bar.high());
            } else if (shootingStar(bar) && advancing(bars, ema20, i)) {
                resolve(hits, "SHOOTING_STAR", i, bars, "BEARISH", i + 1 < bars.size() && bars.get(i + 1).close() < bar.low());
            }
            if (doji(bar) && extended(bars, i)) {
                hits.add(new Hit("DOJI", i, i, State.UNCONFIRMED, "NONE"));
                if (i + 1 < bars.size()) {
                    boolean resolved = bars.get(i + 1).close() != bar.close();
                    hits.add(new Hit("DOJI", i, i + 1, resolved ? State.CONFIRMED : State.FAILED, directionOfNext(bars, i)));
                }
            }
            if (i > 0 && bullishEngulfing(bars.get(i - 1), bar) && declining(bars, ema20, i)) {
                double mid = (bar.open() + bar.close()) / 2.0;
                resolve(hits, "BULLISH_ENGULFING", i, bars, "BULLISH", i + 1 < bars.size() && bars.get(i + 1).close() >= mid);
            } else if (i > 0 && bearishEngulfing(bars.get(i - 1), bar) && advancing(bars, ema20, i)) {
                double mid = (bar.open() + bar.close()) / 2.0;
                resolve(hits, "BEARISH_ENGULFING", i, bars, "BEARISH", i + 1 < bars.size() && bars.get(i + 1).close() <= mid);
            }
            if (i >= 2 && morningStar(bars, i) && declining(bars, ema20, i - 2)) {
                hits.add(new Hit("MORNING_STAR", i, i, State.CONFIRMED, "BULLISH"));
                followThrough(hits, bars, i, "MORNING_STAR", "BULLISH", false);
            } else if (i >= 2 && eveningStar(bars, i) && advancing(bars, ema20, i - 2)) {
                hits.add(new Hit("EVENING_STAR", i, i, State.CONFIRMED, "BEARISH"));
                followThrough(hits, bars, i, "EVENING_STAR", "BEARISH", true);
            }
            if (marubozu(bar) && trendAgrees(bar, ema20, i)) {
                hits.add(new Hit("MARUBOZU", i, i, State.CONFIRMED, bar.bullish() ? "BULLISH" : "BEARISH"));
            }
        }
        return hits;
    }

    private static void resolve(List<Hit> hits, String name, int index, List<PriceBar> bars, String direction,
            boolean confirms) {
        hits.add(new Hit(name, index, index, State.UNCONFIRMED, direction));
        if (index + 1 < bars.size()) {
            hits.add(new Hit(name, index, index + 1, confirms ? State.CONFIRMED : State.FAILED, direction));
        }
    }

    private static void followThrough(List<Hit> hits, List<PriceBar> bars, int index, String name, String direction,
            boolean failWhenAbove) {
        if (index + 1 >= bars.size()) {
            return;
        }
        double mid = (bars.get(index).open() + bars.get(index).close()) / 2.0;
        boolean failed = failWhenAbove ? bars.get(index + 1).close() > mid : bars.get(index + 1).close() < mid;
        if (failed) {
            hits.add(new Hit(name, index, index + 1, State.FAILED, direction));
        }
    }

    private static boolean tradable(PriceBar bar, double[] atr, int index) {
        return !Double.isNaN(atr[index]) && bar.range() >= 0.5 * atr[index] && bar.range() > 0;
    }

    private static boolean hammer(PriceBar bar) {
        return bar.body() > 0 && bar.lowerShadow() >= 2 * bar.body() && bar.upperShadow() <= 0.3 * bar.body()
                && Math.min(bar.open(), bar.close()) >= bar.low() + bar.range() * 2.0 / 3.0;
    }

    private static boolean shootingStar(PriceBar bar) {
        return bar.body() > 0 && bar.upperShadow() >= 2 * bar.body() && bar.lowerShadow() <= 0.3 * bar.body()
                && Math.max(bar.open(), bar.close()) <= bar.low() + bar.range() / 3.0;
    }

    private static boolean doji(PriceBar bar) {
        return bar.body() <= 0.1 * bar.range();
    }

    private static boolean bullishEngulfing(PriceBar prior, PriceBar bar) {
        return prior.bearish() && bar.bullish() && Math.min(bar.open(), bar.close()) <= Math.min(prior.open(), prior.close())
                && Math.max(bar.open(), bar.close()) >= Math.max(prior.open(), prior.close());
    }

    private static boolean bearishEngulfing(PriceBar prior, PriceBar bar) {
        return prior.bullish() && bar.bearish() && Math.min(bar.open(), bar.close()) <= Math.min(prior.open(), prior.close())
                && Math.max(bar.open(), bar.close()) >= Math.max(prior.open(), prior.close());
    }

    private static boolean morningStar(List<PriceBar> bars, int index) {
        PriceBar first = bars.get(index - 2);
        PriceBar middle = bars.get(index - 1);
        PriceBar last = bars.get(index);
        return first.bearish() && first.body() >= 0.6 * first.range() && middle.body() <= 0.3 * middle.range()
                && last.bullish() && last.body() >= 0.6 * last.range()
                && last.close() > (first.open() + first.close()) / 2.0;
    }

    private static boolean eveningStar(List<PriceBar> bars, int index) {
        PriceBar first = bars.get(index - 2);
        PriceBar middle = bars.get(index - 1);
        PriceBar last = bars.get(index);
        return first.bullish() && first.body() >= 0.6 * first.range() && middle.body() <= 0.3 * middle.range()
                && last.bearish() && last.body() >= 0.6 * last.range()
                && last.close() < (first.open() + first.close()) / 2.0;
    }

    private static boolean marubozu(PriceBar bar) {
        return bar.body() >= 0.9 * bar.range();
    }

    private static boolean declining(List<PriceBar> bars, double[] ema20, int index) {
        return context(bars, ema20, index, false);
    }

    private static boolean advancing(List<PriceBar> bars, double[] ema20, int index) {
        return context(bars, ema20, index, true);
    }

    private static boolean context(List<PriceBar> bars, double[] ema20, int index, boolean advance) {
        if (index < 5 || Double.isNaN(ema20[index])) {
            return false;
        }
        boolean side = advance ? bars.get(index).close() > ema20[index] : bars.get(index).close() < ema20[index];
        int moves = 0;
        for (int j = index - 4; j <= index; j++) {
            boolean step = advance ? bars.get(j).close() > bars.get(j - 1).close() : bars.get(j).close() < bars.get(j - 1).close();
            if (step) {
                moves++;
            }
        }
        return side && moves >= 3;
    }

    private static boolean extended(List<PriceBar> bars, int index) {
        if (index < 5 || bars.get(index - 5).close() == 0) {
            return false;
        }
        return Math.abs(bars.get(index).close() - bars.get(index - 5).close()) / bars.get(index - 5).close() >= 0.03;
    }

    private static boolean trendAgrees(PriceBar bar, double[] ema20, int index) {
        if (Double.isNaN(ema20[index])) {
            return false;
        }
        return bar.bullish() ? bar.close() > ema20[index] : bar.close() < ema20[index];
    }

    private static String directionOfNext(List<PriceBar> bars, int index) {
        if (index + 1 >= bars.size()) {
            return "NONE";
        }
        double next = bars.get(index + 1).close();
        if (next > bars.get(index).close()) {
            return "BULLISH";
        }
        if (next < bars.get(index).close()) {
            return "BEARISH";
        }
        return "NONE";
    }
}
