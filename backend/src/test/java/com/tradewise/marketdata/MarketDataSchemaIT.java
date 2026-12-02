package com.tradewise.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.IntegrationTest;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class MarketDataSchemaIT {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Test
    void candleTablesAreHypertablesAndOnlyIntradayIsCompressed() {
        Map<String, Boolean> compression = jdbc.sql("""
                SELECT hypertable_name, compression_enabled
                FROM timescaledb_information.hypertables WHERE hypertable_schema = 'md'""")
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getBoolean(2)))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        assertThat(compression).containsExactlyInAnyOrderEntriesOf(Map.of("candle", true, "candle_daily", false));
        assertThat(jdbc.sql("""
                SELECT count(*) FROM timescaledb_information.jobs
                WHERE hypertable_name = 'candle' AND proc_name = 'policy_compression'""")
                .query(Long.class).single()).isOne();
    }

    @Test
    void inconsistentProviderBarsAreStoredForTheQualityCheckerToReport() {
        inRolledBackTransaction(() -> {
            long id = insertInstrument("TESTCO");
            jdbc.sql("""
                    INSERT INTO md.candle_daily (instrument_id, bar_time, open, high, low, close, volume, source)
                    VALUES (:id, '2026-01-05T00:00:00+05:30', 100, 90, 95, 98, 0, 'ANGEL_ONE')""")
                    .param("id", id).update();

            assertThat(jdbc.sql("SELECT count(*) FROM md.candle_daily WHERE instrument_id = :id")
                    .param("id", id).query(Long.class).single()).isOne();
        });
    }

    @Test
    void onlyOneUnfinishedSyncJobPerInstrumentAndInterval() {
        inRolledBackTransaction(() -> {
            long id = insertInstrument("TESTJOB");
            String insert = """
                    INSERT INTO md.sync_job (job_type, provider, instrument_id, interval, range_from, range_to, status)
                    VALUES ('BACKFILL', 'ANGEL_ONE', :id, '1d', '2016-01-01Z', '2026-01-01Z', :status)""";
            jdbc.sql(insert).param("id", id).param("status", "DONE").update();
            jdbc.sql(insert).param("id", id).param("status", "PENDING").update();

            assertThatThrownBy(() -> jdbc.sql(insert).param("id", id).param("status", "PAUSED").update())
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void openQualityIssuesAreNotDuplicatedEvenWithoutABarTime() {
        inRolledBackTransaction(() -> {
            long id = insertInstrument("TESTDQ");
            String insert = """
                    INSERT INTO md.data_quality_issue (instrument_id, interval, issue_type, severity)
                    VALUES (:id, '1d', 'STALE', 'WARN')""";
            jdbc.sql(insert).param("id", id).update();

            assertThatThrownBy(() -> jdbc.sql(insert).param("id", id).update())
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    @Test
    void corporateActionFactorsMustShrinkPrices() {
        inRolledBackTransaction(() -> {
            long id = insertInstrument("TESTCA");
            assertThatThrownBy(() -> jdbc.sql("""
                    INSERT INTO ref.corporate_action
                        (instrument_id, action_type, ex_date, ratio_numerator, ratio_denominator, price_factor, source)
                    VALUES (:id, 'SPLIT', '2026-01-05', 1, 2, 2.0, 'test')""")
                    .param("id", id).update())
                    .isInstanceOf(DataIntegrityViolationException.class);
        });
    }

    private long insertInstrument(String symbol) {
        return jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, 'NSE', 'EQ', 'Schema test') RETURNING id""")
                .param("symbol", symbol).query(Long.class).single();
    }

    private void inRolledBackTransaction(Runnable body) {
        tx.executeWithoutResult(status -> {
            try {
                body.run();
            } finally {
                status.setRollbackOnly();
            }
        });
    }
}
