package com.tradewise.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Swings are confirmed only after {@code k} bars close to the right, so a point is never revised once it is published.
 */
public final class MarketStructure {

    private MarketStructure() {
    }

    public enum Trend {
        UP, DOWN, RANGE
    }

    public record Swing(int index, int knownAt, String kind, double price, String label) {
    }

    public record Zone(double low, double high, String kind, int touches, double volume, int lastIndex) {
    }

    public record FibLevel(String ratio, double price) {
    }

    public record Breakout(int index, int knownAt, String direction, String state, double level) {
    }

    public record Reading(List<Swing> swings, Trend trend, List<Zone> zones, List<FibLevel> fibonacci,
            List<Breakout> breakouts) {
    }

    public static Reading read(List<PriceBar> bars) {
        return read(bars, 3);
    }

    public static Reading read(List<PriceBar> bars, int k) {
        List<Swing> swings = swings(bars, k);
        double[] atr = TechnicalSeries.atr(bars, 14);
        double[] ema50 = TechnicalSeries.ema(bars, 50);
        double[] adx = TechnicalSeries.adx(bars, 14).adx();
        double[] relativeVolume = TechnicalSeries.relativeVolume(bars, 20);
        int last = bars.size() - 1;
        double atrNow = last >= 0 ? atr[last] : Double.NaN;
        List<Zone> zones = zones(swings, bars, atrNow, last);
        return new Reading(swings, trend(swings, bars, ema50, adx), zones, fibonacci(swings),
                breakouts(bars, swings, atr, relativeVolume));
    }

    static List<Swing> swings(List<PriceBar> bars, int k) {
        List<Swing> raw = new ArrayList<>();
        for (int i = k; i + k < bars.size(); i++) {
            if (strictExtreme(bars, i, k, true)) {
                raw.add(new Swing(i, i + k, "HIGH", bars.get(i).high(), null));
            } else if (strictExtreme(bars, i, k, false)) {
                raw.add(new Swing(i, i + k, "LOW", bars.get(i).low(), null));
            }
        }
        Double previousHigh = null;
        Double previousLow = null;
        List<Swing> labelled = new ArrayList<>();
        for (Swing swing : raw) {
            String label = null;
            if ("HIGH".equals(swing.kind()) && previousHigh != null) {
                label = swing.price() > previousHigh ? "HH" : "LH";
            }
            if ("LOW".equals(swing.kind()) && previousLow != null) {
                label = swing.price() > previousLow ? "HL" : "LL";
            }
            if ("HIGH".equals(swing.kind())) {
                previousHigh = swing.price();
            } else {
                previousLow = swing.price();
            }
            labelled.add(new Swing(swing.index(), swing.knownAt(), swing.kind(), swing.price(), label));
        }
        return labelled;
    }

    private static boolean strictExtreme(List<PriceBar> bars, int index, int k, boolean high) {
        double price = high ? bars.get(index).high() : bars.get(index).low();
        for (int j = index - k; j <= index + k; j++) {
            if (j == index) {
                continue;
            }
            double other = high ? bars.get(j).high() : bars.get(j).low();
            if (high ? other >= price : other <= price) {
                return false;
            }
        }
        return true;
    }

    static Trend trend(List<Swing> swings, List<PriceBar> bars, double[] ema50, double[] adx) {
        if (bars.isEmpty()) {
            return Trend.RANGE;
        }
        int last = bars.size() - 1;
        if (!Double.isNaN(adx[last]) && adx[last] < 20) {
            return Trend.RANGE;
        }
        List<Swing> highs = swings.stream().filter(swing -> "HIGH".equals(swing.kind())).toList();
        List<Swing> lows = swings.stream().filter(swing -> "LOW".equals(swing.kind())).toList();
        if (highs.size() < 2 || lows.size() < 2 || Double.isNaN(ema50[last]) || last == 0 || Double.isNaN(ema50[last - 1])) {
            return Trend.RANGE;
        }
        boolean higherHighs = highs.get(highs.size() - 1).price() > highs.get(highs.size() - 2).price();
        boolean higherLows = lows.get(lows.size() - 1).price() > lows.get(lows.size() - 2).price();
        boolean lowerHighs = highs.get(highs.size() - 1).price() < highs.get(highs.size() - 2).price();
        boolean lowerLows = lows.get(lows.size() - 1).price() < lows.get(lows.size() - 2).price();
        boolean above = bars.get(last).close() > ema50[last] && ema50[last] > ema50[last - 1];
        boolean below = bars.get(last).close() < ema50[last] && ema50[last] < ema50[last - 1];
        if (higherHighs && higherLows && above) {
            return Trend.UP;
        }
        if (lowerHighs && lowerLows && below) {
            return Trend.DOWN;
        }
        return Trend.RANGE;
    }

    static List<Zone> zones(List<Swing> swings, List<PriceBar> bars, double atr, int asOf) {
        if (Double.isNaN(atr) || atr <= 0 || bars.isEmpty()) {
            return List.of();
        }
        double close = bars.get(Math.min(asOf, bars.size() - 1)).close();
        List<Swing> usable = swings.stream().filter(swing -> swing.knownAt() <= asOf)
                .sorted(Comparator.comparingDouble(Swing::price)).toList();
        List<Zone> zones = new ArrayList<>();
        List<Swing> cluster = new ArrayList<>();
        for (Swing swing : usable) {
            if (cluster.isEmpty() || Math.abs(swing.price() - average(cluster)) <= 0.5 * atr) {
                cluster.add(swing);
            } else {
                zones.add(zone(cluster, bars, close));
                cluster = new ArrayList<>();
                cluster.add(swing);
            }
        }
        if (!cluster.isEmpty()) {
            zones.add(zone(cluster, bars, close));
        }
        return zones;
    }

    private static Zone zone(List<Swing> cluster, List<PriceBar> bars, double close) {
        double low = cluster.stream().mapToDouble(Swing::price).min().orElseThrow();
        double high = cluster.stream().mapToDouble(Swing::price).max().orElseThrow();
        double volume = cluster.stream().mapToDouble(swing -> bars.get(swing.index()).volume()).sum();
        int lastIndex = cluster.stream().mapToInt(Swing::index).max().orElse(0);
        String kind = ((low + high) / 2.0) >= close ? "RESISTANCE" : "SUPPORT";
        return new Zone(low, high, kind, cluster.size(), volume, lastIndex);
    }

    private static double average(List<Swing> swings) {
        return swings.stream().mapToDouble(Swing::price).average().orElse(0);
    }

    static List<FibLevel> fibonacci(List<Swing> swings) {
        Swing lastHigh = null;
        Swing lastLow = null;
        for (Swing swing : swings) {
            if ("HIGH".equals(swing.kind())) {
                lastHigh = swing;
            } else {
                lastLow = swing;
            }
        }
        if (lastHigh == null || lastLow == null) {
            return List.of();
        }
        double span = Math.abs(lastHigh.price() - lastLow.price());
        boolean upLeg = lastHigh.index() > lastLow.index();
        double start = upLeg ? lastHigh.price() : lastLow.price();
        double direction = upLeg ? -1 : 1;
        return List.of(
                new FibLevel("0.382", start + direction * span * 0.382),
                new FibLevel("0.500", start + direction * span * 0.500),
                new FibLevel("0.618", start + direction * span * 0.618));
    }

    static List<Breakout> breakouts(List<PriceBar> bars, List<Swing> swings, double[] atr, double[] relativeVolume) {
        List<Breakout> events = new ArrayList<>();
        for (int i = 0; i < bars.size(); i++) {
            if (Double.isNaN(atr[i]) || atr[i] <= 0 || Double.isNaN(relativeVolume[i])) {
                continue;
            }
            PriceBar bar = bars.get(i);
            if (relativeVolume[i] < 1.5 || bar.range() < atr[i]) {
                continue;
            }
            for (Zone zone : zones(swings, bars, atr[i], i)) {
                if (zone.lastIndex() >= i) {
                    continue;
                }
                if ("RESISTANCE".equals(zone.kind()) && bar.close() >= zone.high() + 0.2 * atr[i]) {
                    events.add(new Breakout(i, i, "BREAKOUT", "CONFIRMED", zone.high()));
                    events.addAll(failure(bars, i, zone, "BREAKOUT", zone.high()));
                } else if ("SUPPORT".equals(zone.kind()) && bar.close() <= zone.low() - 0.2 * atr[i]) {
                    events.add(new Breakout(i, i, "BREAKDOWN", "CONFIRMED", zone.low()));
                    events.addAll(failure(bars, i, zone, "BREAKDOWN", zone.low()));
                }
            }
        }
        return events;
    }

    private static List<Breakout> failure(List<PriceBar> bars, int index, Zone zone, String direction, double level) {
        int end = Math.min(bars.size() - 1, index + 3);
        for (int j = index + 1; j <= end; j++) {
            double close = bars.get(j).close();
            boolean backInside = close < zone.high() && close > zone.low();
            if (backInside) {
                return List.of(new Breakout(index, j, direction, "FAILED", level));
            }
        }
        return List.of();
    }
}
