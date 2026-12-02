package com.tradewise.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.common.ClockPort;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class NotificationPolicyTest {

    @Test
    void noTradeIsNeverNotifiedAndQuietHoursHoldTheOutbox() {
        assertThat(NotificationPolicy.mayNotify("NO_TRADE")).isFalse();
        assertThat(NotificationPolicy.mayNotify("BUY")).isTrue();
        assertThat(NotificationPolicy.inQuietHours(at(LocalTime.of(23, 0)))).isTrue();
        assertThat(NotificationPolicy.inQuietHours(at(LocalTime.of(6, 30)))).isTrue();
        assertThat(NotificationPolicy.inQuietHours(at(LocalTime.of(10, 0)))).isFalse();
    }

    @Test
    void aDeliveryFailsOnlyAfterTheRetryBudget() {
        assertThat(NotificationPolicy.nextStatus(0, false)).isEqualTo("PENDING");
        assertThat(NotificationPolicy.nextStatus(1, false)).isEqualTo("PENDING");
        assertThat(NotificationPolicy.nextStatus(2, false)).isEqualTo("FAILED");
        assertThat(NotificationPolicy.nextStatus(0, true)).isEqualTo("SENT");
    }

    @Test
    void telegramReachesOnlyTheConfiguredChat() {
        AtomicInteger posts = new AtomicInteger();
        TelegramClient client = new TelegramClient("1001", text -> posts.incrementAndGet());
        assertThatThrownBy(() -> client.send("9999", "hello")).isInstanceOf(IllegalArgumentException.class);
        assertThat(posts).hasValue(0);
        client.send("1001", "hello");
        assertThat(posts).hasValue(1);
    }

    private static java.time.ZonedDateTime at(LocalTime time) {
        return LocalDate.of(2026, 1, 5).atTime(time).atZone(ClockPort.MARKET_ZONE);
    }
}
