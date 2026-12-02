package com.tradewise.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AuditHasherTest {

    private static final Instant AT = Instant.parse("2026-12-02T10:15:30.123456Z");

    private final AuditHasher hasher = new AuditHasher(JsonMapper.builder().build());

    @Test
    void canonicalDetailsSortKeys() {
        assertThat(hasher.canonicalDetails(Map.of("b", "2", "a", "1"))).isEqualTo("{\"a\":\"1\",\"b\":\"2\"}");
    }

    @Test
    void storedJsonInAnyKeyOrderCanonicalisesTheSame() {
        assertThat(hasher.canonicalDetailsFromStoredJson("{\"b\": \"2\", \"a\": \"1\"}"))
                .isEqualTo(hasher.canonicalDetails(Map.of("a", "1", "b", "2")));
    }

    @Test
    void hashIsDeterministicSha256Hex() {
        String first = hash("{}", "LOGIN_SUCCEEDED");

        assertThat(first).hasSize(64).matches("[0-9a-f]+").isEqualTo(hash("{}", "LOGIN_SUCCEEDED"));
    }

    @Test
    void anyFieldChangeChangesTheHash() {
        String base = hash("{\"a\":\"1\"}", "LOGIN_SUCCEEDED");

        assertThat(hash("{\"a\":\"2\"}", "LOGIN_SUCCEEDED")).isNotEqualTo(base);
        assertThat(hash("{\"a\":\"1\"}", "LOGIN_FAILED")).isNotEqualTo(base);
        assertThat(hasher.hash("f".repeat(64), AT, AuditActor.USER, "owner", "LOGIN_SUCCEEDED", null, null,
                "{\"a\":\"1\"}")).isNotEqualTo(base);
    }

    private String hash(String details, String eventType) {
        return hasher.hash(AuditHasher.GENESIS_HASH, AT, AuditActor.USER, "owner", eventType, null, null, details);
    }
}
