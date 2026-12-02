package com.tradewise.api.backtest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
class BacktestIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void aRunStoresTheReportAndRefusesToCancelAFinishedJob() throws Exception {
        long instrumentId = jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, 'NSE', 'EQ', 'Backtest test') RETURNING id""")
                .param("symbol", "BT" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .query(Long.class).single();
        LocalDate start = LocalDate.of(2024, 1, 1);
        for (int i = 0; i < 40; i++) {
            jdbc.sql("""
                    INSERT INTO md.candle_daily (instrument_id, bar_time, open, high, low, close, volume, source)
                    VALUES (:id, :time, 100, 102, 98, 101, 1000, 'ANGEL_ONE')""")
                    .param("id", instrumentId)
                    .param("time", Timestamp.from(start.plusDays(i).atStartOfDay(ClockPort.MARKET_ZONE).toInstant()))
                    .update();
        }
        String body = mvc.perform(post("/api/v1/backtests").with(user(IntegrationTest.OWNER).roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"SWING\",\"instrumentIds\":[" + instrumentId + "]}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.backtestId").exists())
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll("\\D", ""));
        mvc.perform(get("/api/v1/backtests/" + id).with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.costsVerified").value(false))
                .andExpect(jsonPath("$.warnings").value(org.hamcrest.Matchers.containsString("SURVIVORSHIP_BIAS")));
        mvc.perform(get("/api/v1/backtests/" + id + "/report").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("unverified")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("LOW_TRADE_COUNT")));
        mvc.perform(get("/api/v1/backtests/" + id + "/equity").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/backtests/" + id + "/cancel").with(user(IntegrationTest.OWNER).roles("OWNER")).with(csrf()))
                .andExpect(status().isConflict());
    }
}
