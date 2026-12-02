package com.tradewise.api.analysis;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class AnalysisApiIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void indicatorsPatternsAndStructureAreReadableForStoredDailyBars() throws Exception {
        long id = instrument();
        LocalDate start = LocalDate.of(2024, 1, 1);
        for (int i = 0; i < 30; i++) {
            jdbc.sql("""
                    INSERT INTO md.candle_daily (instrument_id, bar_time, open, high, low, close, volume, source)
                    VALUES (:id, :time, 100, 102, 99, 101, 1000, 'ANGEL_ONE')""")
                    .param("id", id)
                    .param("time", Timestamp.from(start.plusDays(i).atStartOfDay(com.tradewise.common.ClockPort.MARKET_ZONE).toInstant()))
                    .update();
        }
        mvc.perform(get("/api/v1/instruments/" + id + "/indicators").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.values.sma20").value("101"))
                .andExpect(jsonPath("$.values.rsi14").exists());
        mvc.perform(get("/api/v1/instruments/" + id + "/patterns").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.patterns").isArray());
        mvc.perform(get("/api/v1/instruments/" + id + "/structure").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trend").exists());
        mvc.perform(get("/api/v1/instruments/999999/indicators").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isNotFound());
    }

    private long instrument() {
        return jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, 'NSE', 'EQ', 'Analysis test') RETURNING id""")
                .param("symbol", "AN" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .query(Long.class).single();
    }
}
