package com.tradewise.audit;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Verifies the audit hash chain at startup and daily; exposes the result as a metric. */
@Component
class AuditChainMonitor {

    private static final Logger log = LoggerFactory.getLogger(AuditChainMonitor.class);

    private final AuditChainVerifier verifier;
    private final AtomicInteger chainValid = new AtomicInteger(1);

    AuditChainMonitor(AuditChainVerifier verifier, MeterRegistry registry) {
        this.verifier = verifier;
        Gauge.builder("tradewise.audit.chain.valid", chainValid, AtomicInteger::get)
                .description("1 when the audit hash chain verifies, 0 when tampering is detected")
                .register(registry);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 0 6 * * *", zone = "Asia/Kolkata")
    void verify() {
        AuditChainVerification result = verifier.verify();
        chainValid.set(result.valid() ? 1 : 0);
        if (result.valid()) {
            log.info("Audit chain verified ({} rows)", result.rowsChecked());
        } else {
            log.error("Audit chain BROKEN at id {}: {}", result.firstBrokenId(), result.problem());
        }
    }
}
