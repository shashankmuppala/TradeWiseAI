package com.tradewise.marketdata.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.IntegrationTest;
import com.tradewise.common.ClockPort;
import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.MarketDataPort;
import com.tradewise.marketdata.ProviderCapabilities;
import com.tradewise.marketdata.ProviderInstrument;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.RateBand;
import com.tradewise.marketdata.RawCandle;
import com.tradewise.marketdata.limit.MultiBandLimiter;
import com.tradewise.marketdata.refdata.ReferenceDataImporter;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class BackfillIT {

    private static final Instant FROM = LocalDate.of(2024, 1, 1).atStartOfDay(ClockPort.MARKET_ZONE).toInstant();
    private static final Instant TO = LocalDate.of(2024, 1, 4).atStartOfDay(ClockPort.MARKET_ZONE).toInstant();

    @Autowired
    BackfillService backfill;

    @Autowired
    ReferenceDataImporter importer;

    @Autowired
    JdbcClient jdbc;

    @Test
    void aStoppedBackfillResumesWithoutDuplicatingBars() {
        long instrumentId = instrument("BACKFILLCO");
        CountingPort port = new CountingPort();
        MultiBandLimiter limiter = new MultiBandLimiter(List.of(RateBand.perHour(10)), () -> Instant.EPOCH);
        long jobId = backfill.requestBackfill(ProviderKey.ANGEL_ONE, instrumentId, Interval.ONE_DAY, FROM, TO,
                port.capabilities());

        assertThat(backfill.runNextChunk(jobId, port, limiter).status()).isEqualTo("RUNNING");
        long afterOneChunk = bars(instrumentId);
        BackfillService.ChunkResult second = backfill.runNextChunk(jobId, port, limiter);
        BackfillService.ChunkResult third = backfill.runNextChunk(jobId, port, limiter);

        assertThat(third.status()).isEqualTo("DONE");
        assertThat(bars(instrumentId)).isEqualTo(3).isGreaterThan(afterOneChunk);
        assertThat(backfill.requestBackfill(ProviderKey.ANGEL_ONE, instrumentId, Interval.ONE_DAY, FROM, TO,
                port.capabilities())).isNotEqualTo(jobId);
        assertThat(bars(instrumentId)).isEqualTo(3);
        assertThat(second.bars()).isEqualTo(1);
        assertThat(port.calls).hasValue(3);
    }

    @Test
    void theNextChunkPausesWhenTheLimiterIsExhausted() {
        long instrumentId = instrument("LIMITEDCO");
        CountingPort port = new CountingPort();
        MultiBandLimiter limiter = new MultiBandLimiter(List.of(RateBand.perHour(1)), () -> Instant.EPOCH);
        long jobId = backfill.requestBackfill(ProviderKey.ANGEL_ONE, instrumentId, Interval.ONE_DAY, FROM, TO,
                port.capabilities());

        assertThat(backfill.runNextChunk(jobId, port, limiter).status()).isEqualTo("RUNNING");
        assertThat(backfill.runNextChunk(jobId, port, limiter).status()).isEqualTo("PAUSED");
        assertThat(port.calls).hasValue(1);
        assertThat(backfill.resume(jobId)).isTrue();
    }

    @Test
    void importsTheRelianceBonusAndDrReddysSplit() {
        importer.importInstruments("""
                symbol,exchange,segment,name
                RELIANCE,NSE,EQ,Reliance Industries
                DRREDDY,NSE,EQ,Dr Reddy's Laboratories
                """);
        int written = importer.importActions("""
                symbol,exchange,action_type,ex_date,ratio_numerator,ratio_denominator,source
                RELIANCE,NSE,BONUS,2017-09-07,1,1,NSE/FAOP/35751
                DRREDDY,NSE,SPLIT,2024-10-28,1,5,face value 5 to 1
                """);

        assertThat(written).isEqualTo(2);
        assertThat(jdbc.sql("""
                SELECT price_factor FROM ref.corporate_action a
                JOIN ref.instrument i ON i.id = a.instrument_id
                WHERE i.symbol = 'RELIANCE' AND a.ex_date = '2017-09-07'""")
                .query(BigDecimal.class).single()).isEqualByComparingTo("0.5");
        assertThat(jdbc.sql("""
                SELECT price_factor FROM ref.corporate_action a
                JOIN ref.instrument i ON i.id = a.instrument_id
                WHERE i.symbol = 'DRREDDY'""")
                .query(BigDecimal.class).single()).isEqualByComparingTo("0.2");
    }

    private long instrument(String symbol) {
        long id = jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, 'NSE', 'EQ', 'Backfill test') RETURNING id""")
                .param("symbol", symbol).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO ref.provider_instrument (instrument_id, provider, provider_token, provider_symbol, valid_from)
                VALUES (:id, 'ANGEL_ONE', :token, :symbol, '2024-01-01')""")
                .param("id", id).param("token", symbol).param("symbol", symbol).update();
        return id;
    }

    private long bars(long instrumentId) {
        return jdbc.sql("SELECT count(*) FROM md.candle_daily WHERE instrument_id = :id")
                .param("id", instrumentId).query(Long.class).single();
    }

    /** One daily bar per chunk. The max span is one day, so three days take three calls. */
    private static final class CountingPort implements MarketDataPort {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public ProviderKey providerKey() {
            return ProviderKey.ANGEL_ONE;
        }

        @Override
        public ProviderCapabilities capabilities() {
            return new ProviderCapabilities(Set.of(Exchange.NSE), Map.of(Interval.ONE_DAY, Duration.ofDays(1)),
                    List.of(RateBand.perHour(10)));
        }

        @Override
        public Stream<ProviderInstrument> instruments() {
            return Stream.empty();
        }

        @Override
        public List<RawCandle> candles(CandleRequest request) {
            calls.incrementAndGet();
            return List.of(new RawCandle(request.from(), new BigDecimal("100"), new BigDecimal("110"),
                    new BigDecimal("90"), new BigDecimal("105"), 1000, null));
        }
    }
}
