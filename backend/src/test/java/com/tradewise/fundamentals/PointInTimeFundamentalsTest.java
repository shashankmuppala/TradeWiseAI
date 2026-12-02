package com.tradewise.fundamentals;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.fundamentals.PointInTimeFundamentals.Fact;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PointInTimeFundamentalsTest {

    @Test
    void sampleFiguresMatchTheFixtureAndLaterFilingsStayHidden() throws Exception {
        List<Fact> facts;
        try (var reader = new InputStreamReader(
                getClass().getResourceAsStream("/fundamentals/sample.csv"), StandardCharsets.UTF_8)) {
            facts = SampleFundamentals.read(reader);
        }
        Instant beforeFiling = Instant.parse("2024-04-01T00:00:00Z");
        Instant afterReliance = Instant.parse("2024-05-02T00:00:00Z");
        assertThat(PointInTimeFundamentals.value(facts, "RELIANCE", "REVENUE", "ENERGY", beforeFiling))
                .isEqualTo("UNAVAILABLE");
        assertThat(PointInTimeFundamentals.value(facts, "RELIANCE", "REVENUE", "ENERGY", afterReliance))
                .isEqualTo("1000.00");
        assertThat(PointInTimeFundamentals.value(facts, "HDFCBANK", "NIM", "BANK", afterReliance))
                .isEqualTo("3.40");
        assertThat(PointInTimeFundamentals.value(facts, "HDFCBANK", "INVENTORY_DAYS", "BANK", afterReliance))
                .isEqualTo("UNAVAILABLE");
        assertThat(PointInTimeFundamentals.value(facts, "RELIANCE", "ROE", "ENERGY", afterReliance))
                .isEqualTo("UNAVAILABLE")
                .isNotEqualTo("0");
    }
}
