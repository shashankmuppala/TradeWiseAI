package com.tradewise.marketdata.refdata;

import com.tradewise.marketdata.quality.PriceAdjustment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Imports reference files the user downloads from the exchange. Columns, with a header row:
 *
 * <pre>
 * instruments: symbol,exchange,segment,name
 * calendar:    exchange,trade_date,session_type,open_time,close_time
 * actions:     symbol,exchange,action_type,ex_date,ratio_numerator,ratio_denominator,source
 * </pre>
 */
@Component
public class ReferenceDataImporter {

    private final JdbcClient jdbc;

    public ReferenceDataImporter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public int importInstruments(String csv) {
        return rows(csv, (column) -> jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, :exchange, :segment, :name)
                ON CONFLICT (exchange, symbol, segment) DO NOTHING""")
                .param("symbol", column[0])
                .param("exchange", column[1])
                .param("segment", column[2])
                .param("name", column[3])
                .update());
    }

    public int importCalendar(String csv) {
        return rows(csv, (column) -> jdbc.sql("""
                INSERT INTO ref.trading_calendar (exchange, trade_date, session_type, open_time, close_time)
                VALUES (:exchange, :date, :session, CAST(:open AS time), CAST(:close AS time))
                ON CONFLICT (exchange, trade_date) DO NOTHING""")
                .param("exchange", column[0])
                .param("date", LocalDate.parse(column[1]))
                .param("session", column[2])
                .param("open", blank(column[3]))
                .param("close", blank(column[4]))
                .update());
    }

    public int importActions(String csv) {
        return rows(csv, (column) -> {
            Long instrumentId = jdbc.sql("""
                    SELECT id FROM ref.instrument WHERE symbol = :symbol AND exchange = :exchange""")
                    .param("symbol", column[0]).param("exchange", column[1]).query(Long.class).optional()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown instrument " + column[0]));
            PriceAdjustment.ActionType type = PriceAdjustment.ActionType.valueOf(column[2]);
            BigDecimal before = new BigDecimal(column[4]);
            BigDecimal after = new BigDecimal(column[5]);
            return jdbc.sql("""
                    INSERT INTO ref.corporate_action
                        (instrument_id, action_type, ex_date, ratio_numerator, ratio_denominator, price_factor, source)
                    VALUES (:id, :type, :exDate, :before, :after, :factor, :source)
                    ON CONFLICT (instrument_id, action_type, ex_date) DO NOTHING""")
                    .param("id", instrumentId)
                    .param("type", type.name())
                    .param("exDate", LocalDate.parse(column[3]))
                    .param("before", before)
                    .param("after", after)
                    .param("factor", PriceAdjustment.factor(type, before, after))
                    .param("source", column[6])
                    .update();
        });
    }

    private int rows(String csv, Function<String[], Integer> insert) {
        int written = 0;
        boolean header = true;
        for (String line : csv.lines().map(String::trim).filter(line -> !line.isEmpty()).toList()) {
            if (header) {
                header = false;
                continue;
            }
            written += insert.apply(line.split(",", -1));
        }
        return written;
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
