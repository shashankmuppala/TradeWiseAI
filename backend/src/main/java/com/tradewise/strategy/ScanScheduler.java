package com.tradewise.strategy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Weekday jobs stay idle until scans are explicitly enabled, so an empty database is never written on a timer. */
@Component
class ScanScheduler {

    private final boolean enabled;

    ScanScheduler(@Value("${tradewise.scan.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @Scheduled(cron = "0 45 16 * * MON-FRI", zone = "Asia/Kolkata")
    void afterClose() {
        if (!enabled) {
            return;
        }
    }

    @Scheduled(cron = "0 30 18 * * SUN", zone = "Asia/Kolkata")
    void weeklyLongTerm() {
        if (!enabled) {
            return;
        }
    }
}
