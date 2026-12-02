package com.tradewise.api.analysis;

import com.tradewise.analysis.PriceBar;
import com.tradewise.common.ClockPort;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.quality.PriceAdjustment;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Loads stored bars and applies corporate-action factors in memory. Raw rows are not rewritten. */
@Component
public class CandleSeriesReader {

    private final JdbcClient jdbc;

    CandleSeriesReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<PriceBar> load(long instrumentId, Interval interval, Instant asOf, boolean adjusted) {
        if (!exists(instrumentId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown instrument");
        }
        List<PriceBar> bars = read(instrumentId, interval, asOf, adjusted);
        if (asOf == null || bars.isEmpty()) {
            return bars;
        }
        Instant last = bars.get(bars.size() - 1).time();
        return bars.stream().filter(bar -> !bar.time().isAfter(last)).toList();
    }

    List<PriceBar> benchmark(long instrumentId, Interval interval, Instant asOf, boolean adjusted) {
        Long benchmarkId = jdbc.sql("""
                SELECT id FROM ref.instrument
                WHERE exchange = 'NSE' AND symbol = 'NIFTY 50' AND segment = 'INDEX'""")
                .query(Long.class).optional().orElse(null);
        if (benchmarkId == null || benchmarkId == instrumentId) {
            return List.of();
        }
        return read(benchmarkId, interval, asOf, adjusted);
    }

    private boolean exists(long instrumentId) {
        return jdbc.sql("SELECT 1 FROM ref.instrument WHERE id = :id").param("id", instrumentId)
                .query(Integer.class).optional().isPresent();
    }

    private List<PriceBar> read(long instrumentId, Interval interval, Instant asOf, boolean adjusted) {
        String table = interval == Interval.ONE_DAY ? "md.candle_daily" : "md.candle";
        String intervalClause = interval == Interval.ONE_DAY ? "" : " AND interval = :interval";
        String asOfClause = asOf == null ? "" : " AND bar_time <= :asOf";
        var query = jdbc.sql("""
                SELECT bar_time, open, high, low, close, volume
                FROM %s
                WHERE instrument_id = :id%s%s
                ORDER BY bar_time""".formatted(table, intervalClause, asOfClause))
                .param("id", instrumentId);
        if (interval != Interval.ONE_DAY) {
            query = query.param("interval", interval.code());
        }
        if (asOf != null) {
            query = query.param("asOf", Timestamp.from(asOf));
        }
        List<ActionRow> actions = adjusted ? actions(instrumentId) : List.of();
        return query.query((rs, row) -> toBar(rs.getTimestamp("bar_time").toInstant(), rs.getBigDecimal("open"),
                rs.getBigDecimal("high"), rs.getBigDecimal("low"), rs.getBigDecimal("close"), rs.getLong("volume"),
                actions)).list();
    }

    private List<ActionRow> actions(long instrumentId) {
        return jdbc.sql("""
                SELECT action_type, ex_date, price_factor
                FROM ref.corporate_action WHERE instrument_id = :id""")
                .param("id", instrumentId)
                .query((rs, row) -> new ActionRow(PriceAdjustment.ActionType.valueOf(rs.getString("action_type")),
                        rs.getDate("ex_date").toLocalDate(), rs.getBigDecimal("price_factor")))
                .list();
    }

    private static PriceBar toBar(Instant time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
            long volume, List<ActionRow> actions) {
        LocalDate date = time.atZone(ClockPort.MARKET_ZONE).toLocalDate();
        BigDecimal factor = BigDecimal.ONE;
        for (ActionRow action : actions) {
            if (action.exDate().isAfter(date)) {
                factor = factor.multiply(action.priceFactor());
            }
        }
        double scale = factor.doubleValue();
        double adjustedVolume = scale == 0 ? volume : volume / scale;
        return new PriceBar(time, open.doubleValue() * scale, high.doubleValue() * scale, low.doubleValue() * scale,
                close.doubleValue() * scale, adjustedVolume);
    }

    private record ActionRow(PriceAdjustment.ActionType type, LocalDate exDate, BigDecimal priceFactor) {
    }

    static List<PriceBar> align(List<PriceBar> bars, List<PriceBar> benchmark) {
        var byTime = new java.util.HashMap<Instant, PriceBar>();
        for (PriceBar bar : benchmark) {
            byTime.put(bar.time(), bar);
        }
        List<PriceBar> aligned = new ArrayList<>();
        for (PriceBar bar : bars) {
            PriceBar match = byTime.get(bar.time());
            aligned.add(match == null ? new PriceBar(bar.time(), Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0) : match);
        }
        return aligned;
    }
}
