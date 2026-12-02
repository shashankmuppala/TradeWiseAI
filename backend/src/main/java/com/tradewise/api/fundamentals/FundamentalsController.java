package com.tradewise.api.fundamentals;

import com.tradewise.common.ClockPort;
import com.tradewise.fundamentals.PointInTimeFundamentals;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class FundamentalsController {

    private final JdbcClient jdbc;
    private final ClockPort clock;

    FundamentalsController(JdbcClient jdbc, ClockPort clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @GetMapping("/api/v1/instruments/{id}/fundamentals")
    Map<String, String> one(@PathVariable long id, @RequestParam String metric,
            @RequestParam(required = false) Instant asOf) {
        var instrument = jdbc.sql("SELECT sector FROM ref.instrument WHERE id = :id").param("id", id)
                .query((rs, row) -> rs.getString("sector")).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Instant when = asOf == null ? clock.now() : asOf;
        if (!PointInTimeFundamentals.applies(instrument, metric)) {
            return Map.of("metric", metric, "value", PointInTimeFundamentals.UNAVAILABLE);
        }
        String value = jdbc.sql("""
                SELECT value FROM fa.fact
                WHERE instrument_id = :id AND metric = :metric AND published_at <= :asOf
                ORDER BY published_at DESC LIMIT 1""")
                .param("id", id)
                .param("metric", metric)
                .param("asOf", Timestamp.from(when))
                .query((rs, row) -> rs.getBigDecimal("value").toPlainString())
                .optional().orElse(PointInTimeFundamentals.UNAVAILABLE);
        return Map.of("metric", metric, "value", value, "asOf", LocalDate.ofInstant(when, ClockPort.MARKET_ZONE).toString());
    }
}
