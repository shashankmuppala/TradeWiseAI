package com.tradewise.platform.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import java.time.Instant;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLogFormatter;

/** One JSON object per line, with secrets masked in the message and stack trace. Used by the {@code json} profile. */
public class MaskedJsonLogFormatter implements StructuredLogFormatter<ILoggingEvent> {

    private final JsonWriter<ILoggingEvent> writer = JsonWriter.<ILoggingEvent>of(members -> {
        members.add("@timestamp", event -> Instant.ofEpochMilli(event.getTimeStamp()).toString());
        members.add("level", event -> event.getLevel().toString());
        members.add("thread", ILoggingEvent::getThreadName);
        members.add("logger", ILoggingEvent::getLoggerName);
        members.add("message", event -> SecretMasker.mask(event.getFormattedMessage()));
        members.add("stackTrace", ILoggingEvent::getThrowableProxy)
                .whenNotNull()
                .as(MaskedJsonLogFormatter::maskedStackTrace);
    }).withNewLineAtEnd();

    @Override
    public String format(ILoggingEvent event) {
        return writer.writeToString(event);
    }

    private static String maskedStackTrace(IThrowableProxy proxy) {
        return SecretMasker.mask(ThrowableProxyUtil.asString(proxy));
    }
}
