package com.tradewise.marketdata.ingest;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** Counters Prometheus scrapes for the ingestion dashboard. */
@Component
class IngestionMetrics {

    private final MeterRegistry registry;

    IngestionMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void record(String outcome, int bars) {
        Counter.builder("tradewise.backfill.chunks").tag("outcome", outcome).register(registry).increment();
        if (bars > 0) {
            Counter.builder("tradewise.backfill.bars").register(registry).increment(bars);
        }
    }
}
