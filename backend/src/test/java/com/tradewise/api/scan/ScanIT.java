package com.tradewise.api.scan;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class ScanIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void aScanStoresAnImmutableRecommendationAndAnAuditEvent() throws Exception {
        long instrumentId = instrument();
        LocalDate start = LocalDate.of(2024, 1, 1);
        for (int i = 0; i < 40; i++) {
            jdbc.sql("""
                    INSERT INTO md.candle_daily (instrument_id, bar_time, open, high, low, close, volume, source)
                    VALUES (:id, :time, 100, 102, 98, 101, 1000, 'ANGEL_ONE')""")
                    .param("id", instrumentId)
                    .param("time", Timestamp.from(start.plusDays(i).atStartOfDay(com.tradewise.common.ClockPort.MARKET_ZONE).toInstant()))
                    .update();
        }
        long before = jdbc.sql("SELECT count(*) FROM ops.audit_event").query(Long.class).single();
        String body = mvc.perform(post("/api/v1/scans").with(user(IntegrationTest.OWNER).roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"style\":\"SWING\",\"instrumentIds\":[" + instrumentId + "]}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.scanRunId").exists())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/v1/recommendations?style=SWING").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].decision").value("NO_TRADE"))
                .andExpect(jsonPath("$[0].inputsHash").isNotEmpty());
        mvc.perform(get("/api/v1/strategies").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("SWING_PULLBACK"));
        assertThatThrownBy(() -> jdbc.sql("UPDATE rec.recommendation SET score = 1").update())
                .hasMessageContaining("append-only");
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("SELECT count(*) FROM ops.audit_event").query(Long.class).single())
                .isGreaterThan(before);
        org.assertj.core.api.Assertions.assertThat(body).contains("scanRunId");
    }

    private long instrument() {
        return jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES (:symbol, 'NSE', 'EQ', 'Scan test') RETURNING id""")
                .param("symbol", "SC" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .query(Long.class).single();
    }
}
