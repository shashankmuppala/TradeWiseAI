package com.tradewise.api.paper;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import com.tradewise.common.ClockPort;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class PaperIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void anOutcomeDoesNotChangeTheRecommendation() throws Exception {
        long instrumentId = jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, 'NSE', 'EQ', 'Paper test') RETURNING id""")
                .param("symbol", "PP" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .query(Long.class).single();
        LocalDate start = LocalDate.of(2024, 1, 1);
        for (int i = 0; i < 3; i++) {
            double open = i == 2 ? 110 : 100;
            double high = i == 2 ? 130 : 101;
            double low = i == 2 ? 109 : 99;
            double close = i == 2 ? 115 : 100;
            jdbc.sql("""
                    INSERT INTO md.candle_daily (instrument_id, bar_time, open, high, low, close, volume, source)
                    VALUES (:id, :time, :open, :high, :low, :close, 1000, 'ANGEL_ONE')""")
                    .param("id", instrumentId)
                    .param("time", Timestamp.from(start.plusDays(i).atStartOfDay(ClockPort.MARKET_ZONE).toInstant()))
                    .param("open", open)
                    .param("high", high)
                    .param("low", low)
                    .param("close", close)
                    .update();
        }
        long scanId = jdbc.sql("""
                INSERT INTO rec.scan_run (style, status) VALUES ('SWING', 'DONE') RETURNING id""")
                .query(Long.class).single();
        UUID recommendationId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO rec.recommendation
                    (id, scan_run_id, instrument_id, style, decision, entry_price, stop_loss, target_1, score,
                     inputs_hash, created_at)
                VALUES (:id, :scan, :instrument, 'SWING', 'BUY', 100, 90, 120, 60, :hash, :created)""")
                .param("id", recommendationId)
                .param("scan", scanId)
                .param("instrument", instrumentId)
                .param("hash", "a".repeat(64))
                .param("created", Timestamp.from(start.atStartOfDay(ClockPort.MARKET_ZONE).toInstant()))
                .update();
        mvc.perform(post("/api/v1/paper/positions").with(user(IntegrationTest.OWNER).roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recommendationId\":\"" + recommendationId + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/paper/positions").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("CLOSED"))
                .andExpect(jsonPath("$[0].exitReason").value("TARGET"));
        mvc.perform(get("/api/v1/paper/performance").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trades").value(1))
                .andExpect(jsonPath("$.buckets[1].bucket").value("50-69"));
        String decision = jdbc.sql("SELECT decision FROM rec.recommendation WHERE id = :id")
                .param("id", recommendationId).query(String.class).single();
        org.assertj.core.api.Assertions.assertThat(decision).isEqualTo("BUY");
        assertThatThrownBy(() -> jdbc.sql("UPDATE rec.recommendation SET score = 1 WHERE id = :id")
                .param("id", recommendationId).update()).hasMessageContaining("append-only");
    }
}
