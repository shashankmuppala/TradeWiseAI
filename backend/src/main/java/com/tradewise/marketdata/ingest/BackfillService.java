package com.tradewise.marketdata.ingest;

import com.tradewise.common.ClockPort;
import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.MarketDataException;
import com.tradewise.marketdata.MarketDataPort;
import com.tradewise.marketdata.ProviderCapabilities;
import com.tradewise.marketdata.ProviderInstrumentRef;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.RawCandle;
import com.tradewise.marketdata.limit.MultiBandLimiter;
import com.tradewise.marketdata.limit.ProviderCallGuard;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One chunk per call, so a restart continues from {@code cursor}. The cursor moves in the same transaction as the
 * bar upsert, and the provider call happens before that transaction starts.
 */
@Service
public class BackfillService {

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final CandleRepository candles;
    private final ProviderCallGuard guard;
    private final ClockPort clock;
    private final IngestionMetrics metrics;

    public BackfillService(JdbcClient jdbc, TransactionTemplate tx, CandleRepository candles,
            ProviderCallGuard guard, ClockPort clock, IngestionMetrics metrics) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.candles = candles;
        this.guard = guard;
        this.clock = clock;
        this.metrics = metrics;
    }

    public record ChunkResult(long jobId, String status, int bars, Instant cursor) {
    }

    public long requestBackfill(ProviderKey provider, long instrumentId, Interval interval, Instant from,
            Instant to, ProviderCapabilities capabilities) {
        capabilities.maxSpan(interval);
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to");
        }
        return existing(provider, instrumentId, interval).orElseGet(() -> insert(provider, instrumentId, interval,
                from, to));
    }

    /**
     * @param limiter the caller owns the limiter so a test can prove a job pauses instead of exceeding it
     */
    public ChunkResult runNextChunk(long jobId, MarketDataPort port, MultiBandLimiter limiter) {
        Job job = load(jobId);
        if ("DONE".equals(job.status())) {
            return new ChunkResult(jobId, "DONE", 0, job.cursor());
        }
        if (!limiter.tryAcquire()) {
            update(jobId, "PAUSED", job.cursor(), 0, "Rate limit reached; chunk not sent");
            metrics.record("PAUSED", 0);
            return new ChunkResult(jobId, "PAUSED", 0, job.cursor());
        }
        ProviderInstrumentRef ref;
        try {
            ref = providerRef(job);
        } catch (RuntimeException e) {
            update(jobId, "FAILED", job.cursor(), 0, "NO_PROVIDER_TOKEN");
            return new ChunkResult(jobId, "FAILED", 0, job.cursor());
        }
        Instant cursor = job.cursor() == null ? job.rangeFrom() : job.cursor();
        if (!cursor.isBefore(job.rangeTo())) {
            update(jobId, "DONE", cursor, 0, null);
            return new ChunkResult(jobId, "DONE", 0, cursor);
        }
        Instant chunkEnd = cursor.plus(port.capabilities().maxSpan(job.interval()));
        if (chunkEnd.isAfter(job.rangeTo())) {
            chunkEnd = job.rangeTo();
        }
        Instant end = chunkEnd;
        List<RawCandle> bars;
        try {
            bars = guard.call(job.provider(), () -> port.candles(new CandleRequest(ref, job.interval(), cursor, end)));
        } catch (MarketDataException e) {
            String status = e.isRetryable() || e instanceof com.tradewise.marketdata.SessionExpiredException
                    ? "PAUSED" : "FAILED";
            update(jobId, status, job.cursor(), 0, e.getClass().getSimpleName());
            metrics.record(status, 0);
            return new ChunkResult(jobId, status, 0, job.cursor());
        }
        String outcome = end.equals(job.rangeTo()) ? "DONE" : "RUNNING";
        tx.executeWithoutResult(status -> {
            candles.upsert(job.instrumentId(), job.interval(), job.provider().name(), bars);
            update(jobId, outcome, end, bars.size(), null);
        });
        metrics.record(outcome, bars.size());
        return new ChunkResult(jobId, outcome, bars.size(), end);
    }

    private java.util.Optional<Long> existing(ProviderKey provider, long instrumentId, Interval interval) {
        return jdbc.sql("""
                SELECT id FROM md.sync_job
                WHERE job_type = 'BACKFILL' AND provider = :provider AND instrument_id = :instrument
                  AND interval = :interval AND status IN ('PENDING', 'RUNNING', 'PAUSED')""")
                .param("provider", provider.name())
                .param("instrument", instrumentId)
                .param("interval", interval.code())
                .query(Long.class)
                .optional();
    }

    private long insert(ProviderKey provider, long instrumentId, Interval interval, Instant from, Instant to) {
        return jdbc.sql("""
                INSERT INTO md.sync_job (job_type, provider, instrument_id, interval, range_from, range_to)
                VALUES ('BACKFILL', :provider, :instrument, :interval, :from, :to)
                RETURNING id""")
                .param("provider", provider.name())
                .param("instrument", instrumentId)
                .param("interval", interval.code())
                .param("from", timestamp(from))
                .param("to", timestamp(to))
                .query(Long.class)
                .single();
    }

    private Job load(long jobId) {
        return jdbc.sql("""
                SELECT id, provider, instrument_id, interval, range_from, range_to, cursor, status
                FROM md.sync_job WHERE id = :id""")
                .param("id", jobId)
                .query((rs, n) -> new Job(rs.getLong("id"), ProviderKey.valueOf(rs.getString("provider")),
                        rs.getLong("instrument_id"), Interval.fromCode(rs.getString("interval")),
                        rs.getTimestamp("range_from").toInstant(), rs.getTimestamp("range_to").toInstant(),
                        rs.getTimestamp("cursor") == null ? null : rs.getTimestamp("cursor").toInstant(),
                        rs.getString("status")))
                .single();
    }

    private ProviderInstrumentRef providerRef(Job job) {
        record Mapping(String exchange, String token) {
        }
        Mapping mapping = jdbc.sql("""
                SELECT i.exchange, p.provider_token
                FROM ref.provider_instrument p
                JOIN ref.instrument i ON i.id = p.instrument_id
                WHERE p.provider = :provider AND p.instrument_id = :instrument AND p.valid_to IS NULL""")
                .param("provider", job.provider().name())
                .param("instrument", job.instrumentId())
                .query((rs, n) -> new Mapping(rs.getString(1), rs.getString(2)))
                .optional()
                .orElseThrow(() -> new IllegalStateException("No provider token for instrument " + job.instrumentId()));
        return new ProviderInstrumentRef(Exchange.valueOf(mapping.exchange()), mapping.token());
    }

    public boolean resume(long jobId) {
        return jdbc.sql("""
                UPDATE md.sync_job SET status = 'PENDING', last_error = NULL
                WHERE id = :id AND status IN ('PAUSED', 'FAILED')""")
                .param("id", jobId)
                .update() == 1;
    }

    private void update(long jobId, String status, Instant cursor, int bars, String error) {
        jdbc.sql("""
                UPDATE md.sync_job SET status = :status, cursor = CAST(:cursor AS timestamptz), attempts = attempts + 1,
                    bars_written = bars_written + :bars, last_error = :error,
                    started_at = coalesce(started_at, CAST(:now AS timestamptz)),
                    finished_at = CASE WHEN :status IN ('DONE', 'FAILED') THEN CAST(:now AS timestamptz) ELSE NULL END
                WHERE id = :id""")
                .param("status", status)
                .param("cursor", timestamp(cursor))
                .param("bars", bars)
                .param("error", error)
                .param("now", timestamp(clock.now()))
                .param("id", jobId)
                .update();
    }

    private record Job(long id, ProviderKey provider, long instrumentId, Interval interval, Instant rangeFrom,
            Instant rangeTo, Instant cursor, String status) {
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
