package com.tradewise.api.fundamentals;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class FundamentalsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void aFilingIsHiddenUntilItsPublishedDate() throws Exception {
        long instrumentId = jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name, sector)
                VALUES (:symbol, 'NSE', 'EQ', 'Fundamental test', 'ENERGY') RETURNING id""")
                .param("symbol", "FA" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .query(Long.class).single();
        jdbc.sql("""
                INSERT INTO fa.fact (instrument_id, metric, value, period_end, published_at)
                VALUES (:id, 'REVENUE', 1000.00, :period, :published)""")
                .param("id", instrumentId)
                .param("period", LocalDate.parse("2024-03-31"))
                .param("published", Timestamp.from(Instant.parse("2024-05-01T00:00:00Z")))
                .update();
        mvc.perform(get("/api/v1/instruments/" + instrumentId + "/fundamentals")
                        .param("metric", "REVENUE").param("asOf", "2024-04-01T00:00:00Z")
                        .with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("UNAVAILABLE"));
        mvc.perform(get("/api/v1/instruments/" + instrumentId + "/fundamentals")
                        .param("metric", "REVENUE").param("asOf", "2024-05-02T00:00:00Z")
                        .with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("1000.00"));
        mvc.perform(get("/api/v1/instruments/" + instrumentId + "/fundamentals")
                        .param("metric", "ROE").param("asOf", "2024-05-02T00:00:00Z")
                        .with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("UNAVAILABLE"));
    }
}
