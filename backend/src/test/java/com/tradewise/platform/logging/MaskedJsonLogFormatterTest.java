package com.tradewise.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MaskedJsonLogFormatterTest {

    private final Logger logger = new LoggerContext().getLogger("com.tradewise.test");
    private final MaskedJsonLogFormatter formatter = new MaskedJsonLogFormatter();
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void writesOneJsonObjectWithMaskedMessage() {
        LoggingEvent event = new LoggingEvent("fqcn", logger, Level.INFO,
                "Session created with accessToken={}", null, new Object[] {"s3cr3t-value"});

        String line = formatter.format(event);

        assertThat(line).endsWith("\n").doesNotContain("s3cr3t-value");
        Map<?, ?> parsed = json.readValue(line, Map.class);
        assertThat(parsed.get("message")).isEqualTo("Session created with accessToken=****");
        assertThat(parsed.get("level")).isEqualTo("INFO");
        assertThat(parsed.get("logger")).isEqualTo("com.tradewise.test");
        assertThat(parsed.containsKey("stackTrace")).isFalse();
    }

    @Test
    void masksSecretsInStackTraces() {
        LoggingEvent event = new LoggingEvent("fqcn", logger, Level.ERROR, "Provider call failed",
                new IllegalStateException("401 for api_key=abc123"), null);

        String line = formatter.format(event);

        assertThat(line).contains("api_key=****").doesNotContain("abc123");
    }
}
