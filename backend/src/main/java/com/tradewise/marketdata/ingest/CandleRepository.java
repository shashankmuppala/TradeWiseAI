package com.tradewise.marketdata.ingest;

import com.tradewise.common.Interval;
import com.tradewise.marketdata.RawCandle;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Inserts raw bars. A repeated bar with the same values does not bump {@code revision}. */
@Repository
public class CandleRepository {

    private final JdbcClient jdbc;

    public CandleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public int upsert(long instrumentId, Interval interval, String source, List<RawCandle> bars) {
        String sql = interval == Interval.ONE_DAY ? DAILY : INTRADAY;
        int written = 0;
        for (RawCandle bar : bars) {
            var statement = jdbc.sql(sql)
                    .param("id", instrumentId)
                    .param("time", Timestamp.from(bar.openTime()))
                    .param("open", bar.open())
                    .param("high", bar.high())
                    .param("low", bar.low())
                    .param("close", bar.close())
                    .param("volume", bar.volume())
                    .param("oi", bar.openInterest())
                    .param("source", source);
            if (interval != Interval.ONE_DAY) {
                statement = statement.param("interval", interval.code());
            }
            written += statement.update();
        }
        return written;
    }

    private static final String DAILY = """
            INSERT INTO md.candle_daily (instrument_id, bar_time, open, high, low, close, volume, oi, source)
            VALUES (:id, :time, :open, :high, :low, :close, :volume, :oi, :source)
            ON CONFLICT (instrument_id, bar_time, source) DO UPDATE SET
                open = EXCLUDED.open, high = EXCLUDED.high, low = EXCLUDED.low, close = EXCLUDED.close,
                volume = EXCLUDED.volume, oi = EXCLUDED.oi, ingested_at = now(),
                revision = md.candle_daily.revision + 1
            WHERE md.candle_daily.open IS DISTINCT FROM EXCLUDED.open
               OR md.candle_daily.high IS DISTINCT FROM EXCLUDED.high
               OR md.candle_daily.low IS DISTINCT FROM EXCLUDED.low
               OR md.candle_daily.close IS DISTINCT FROM EXCLUDED.close
               OR md.candle_daily.volume IS DISTINCT FROM EXCLUDED.volume""";

    private static final String INTRADAY = """
            INSERT INTO md.candle
                (instrument_id, interval, bar_time, open, high, low, close, volume, oi, source)
            VALUES (:id, :interval, :time, :open, :high, :low, :close, :volume, :oi, :source)
            ON CONFLICT (instrument_id, interval, bar_time, source) DO UPDATE SET
                open = EXCLUDED.open, high = EXCLUDED.high, low = EXCLUDED.low, close = EXCLUDED.close,
                volume = EXCLUDED.volume, oi = EXCLUDED.oi, ingested_at = now(),
                revision = md.candle.revision + 1
            WHERE md.candle.open IS DISTINCT FROM EXCLUDED.open
               OR md.candle.high IS DISTINCT FROM EXCLUDED.high
               OR md.candle.low IS DISTINCT FROM EXCLUDED.low
               OR md.candle.close IS DISTINCT FROM EXCLUDED.close
               OR md.candle.volume IS DISTINCT FROM EXCLUDED.volume""";
}
