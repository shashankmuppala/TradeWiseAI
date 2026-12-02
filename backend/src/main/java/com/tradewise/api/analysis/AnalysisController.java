package com.tradewise.api.analysis;

import com.tradewise.analysis.CandlestickPatterns;
import com.tradewise.analysis.CandlestickPatterns.Hit;
import com.tradewise.analysis.MarketStructure;
import com.tradewise.analysis.MarketStructure.Breakout;
import com.tradewise.analysis.MarketStructure.Reading;
import com.tradewise.analysis.PriceBar;
import com.tradewise.analysis.TechnicalSeries;
import com.tradewise.common.Interval;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AnalysisController {

    private final CandleSeriesReader candles;

    AnalysisController(CandleSeriesReader candles) {
        this.candles = candles;
    }

    record IndicatorResponse(long instrumentId, String interval, Instant asOf, Map<String, String> values) {
    }

    record PatternView(String name, Instant time, String state, String direction) {
    }

    record PatternResponse(long instrumentId, String interval, Instant asOf, List<PatternView> patterns) {
    }

    record SwingView(Instant time, Instant confirmedAt, String kind, String price, String label) {
    }

    record ZoneView(String low, String high, String kind, int touches) {
    }

    record FibView(String ratio, String price) {
    }

    record BreakoutView(Instant time, String direction, String state, String level) {
    }

    record StructureResponse(long instrumentId, String interval, Instant asOf, String trend, List<SwingView> swings,
            List<ZoneView> zones, List<FibView> fibonacci, List<BreakoutView> breakouts) {
    }

    @GetMapping("/api/v1/instruments/{id}/indicators")
    IndicatorResponse indicators(@PathVariable long id, @RequestParam(defaultValue = "1d") String interval,
            @RequestParam(required = false) Instant asOf, @RequestParam(defaultValue = "true") boolean adjusted) {
        Series series = series(id, interval, asOf, adjusted);
        int last = series.bars().size() - 1;
        Map<String, String> values = new LinkedHashMap<>();
        if (last >= 0) {
            put(values, "sma20", TechnicalSeries.sma(series.bars(), 20)[last]);
            put(values, "sma50", TechnicalSeries.sma(series.bars(), 50)[last]);
            put(values, "sma200", TechnicalSeries.sma(series.bars(), 200)[last]);
            put(values, "ema9", TechnicalSeries.ema(series.bars(), 9)[last]);
            put(values, "ema20", TechnicalSeries.ema(series.bars(), 20)[last]);
            put(values, "ema50", TechnicalSeries.ema(series.bars(), 50)[last]);
            put(values, "ema200", TechnicalSeries.ema(series.bars(), 200)[last]);
            put(values, "rsi14", TechnicalSeries.rsi(series.bars(), 14)[last]);
            TechnicalSeries.Macd macd = TechnicalSeries.macd(series.bars());
            put(values, "macd", macd.line()[last]);
            put(values, "macdSignal", macd.signal()[last]);
            put(values, "macdHistogram", macd.histogram()[last]);
            TechnicalSeries.Bands bands = TechnicalSeries.bollinger(series.bars());
            put(values, "bbMiddle", bands.middle()[last]);
            put(values, "bbUpper", bands.upper()[last]);
            put(values, "bbLower", bands.lower()[last]);
            put(values, "atr14", TechnicalSeries.atr(series.bars(), 14)[last]);
            TechnicalSeries.Adx adx = TechnicalSeries.adx(series.bars(), 14);
            put(values, "adx14", adx.adx()[last]);
            put(values, "plusDi", adx.plusDi()[last]);
            put(values, "minusDi", adx.minusDi()[last]);
            put(values, "vwap", TechnicalSeries.anchoredVwap(series.bars())[last]);
            put(values, "relativeVolume", TechnicalSeries.relativeVolume(series.bars(), 20)[last]);
            if (!series.benchmark().isEmpty()) {
                put(values, "relativeStrength", TechnicalSeries.relativeStrength(series.bars(),
                        CandleSeriesReader.align(series.bars(), series.benchmark()), 63)[last]);
            }
        }
        return new IndicatorResponse(id, series.interval().code(), series.asOf(), values);
    }

    @GetMapping("/api/v1/instruments/{id}/patterns")
    PatternResponse patterns(@PathVariable long id, @RequestParam(defaultValue = "1d") String interval,
            @RequestParam(required = false) Instant asOf, @RequestParam(defaultValue = "true") boolean adjusted) {
        Series series = series(id, interval, asOf, adjusted);
        Map<String, Hit> latest = new LinkedHashMap<>();
        for (Hit hit : CandlestickPatterns.detect(series.bars())) {
            latest.merge(hit.name() + "#" + hit.patternIndex(), hit,
                    (left, right) -> right.knownAt() >= left.knownAt() ? right : left);
        }
        List<PatternView> views = latest.values().stream()
                .map(hit -> new PatternView(hit.name(), series.bars().get(hit.patternIndex()).time(), hit.state().name(),
                        hit.direction()))
                .toList();
        return new PatternResponse(id, series.interval().code(), series.asOf(), views);
    }

    @GetMapping("/api/v1/instruments/{id}/structure")
    StructureResponse structure(@PathVariable long id, @RequestParam(defaultValue = "1d") String interval,
            @RequestParam(required = false) Instant asOf, @RequestParam(defaultValue = "true") boolean adjusted) {
        Series series = series(id, interval, asOf, adjusted);
        Reading reading = MarketStructure.read(series.bars());
        Map<Integer, Breakout> latest = new LinkedHashMap<>();
        for (Breakout breakout : reading.breakouts()) {
            latest.merge(breakout.index(), breakout, (left, right) -> right.knownAt() >= left.knownAt() ? right : left);
        }
        return new StructureResponse(id, series.interval().code(), series.asOf(), reading.trend().name(),
                reading.swings().stream().map(swing -> new SwingView(series.bars().get(swing.index()).time(),
                        series.bars().get(swing.knownAt()).time(), swing.kind(), text(swing.price()), swing.label())).toList(),
                reading.zones().stream().map(zone -> new ZoneView(text(zone.low()), text(zone.high()), zone.kind(),
                        zone.touches())).toList(),
                reading.fibonacci().stream().map(level -> new FibView(level.ratio(), text(level.price()))).toList(),
                latest.values().stream().map(event -> new BreakoutView(series.bars().get(event.index()).time(),
                        event.direction(), event.state(), text(event.level()))).toList());
    }

    private Series series(long id, String intervalCode, Instant asOf, boolean adjusted) {
        Interval interval;
        try {
            interval = Interval.fromCode(intervalCode);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        List<PriceBar> bars = candles.load(id, interval, asOf, adjusted);
        List<PriceBar> benchmark = candles.benchmark(id, interval, asOf, adjusted);
        Instant effective = bars.isEmpty() ? asOf : bars.get(bars.size() - 1).time();
        return new Series(interval, effective, bars, benchmark);
    }

    private static void put(Map<String, String> values, String name, double value) {
        String text = text(value);
        if (text != null) {
            values.put(name, text);
        }
    }

    private static String text(double value) {
        if (!Double.isFinite(value)) {
            return null;
        }
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private record Series(Interval interval, Instant asOf, List<PriceBar> bars, List<PriceBar> benchmark) {
    }
}
