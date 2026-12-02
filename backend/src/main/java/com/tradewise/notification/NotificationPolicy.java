package com.tradewise.notification;

import java.time.LocalTime;
import java.time.ZonedDateTime;

/** Decides whether an event may be queued or sent. No broker and no HTTP. */
public final class NotificationPolicy {

    public static final LocalTime QUIET_FROM = LocalTime.of(22, 0);
    public static final LocalTime QUIET_UNTIL = LocalTime.of(7, 0);
    public static final int MAX_ATTEMPTS = 3;

    private NotificationPolicy() {
    }

    public static boolean mayNotify(String decision) {
        return decision == null || !"NO_TRADE".equals(decision);
    }

    public static boolean inQuietHours(ZonedDateTime now) {
        LocalTime time = now.toLocalTime();
        return !time.isBefore(QUIET_FROM) || time.isBefore(QUIET_UNTIL);
    }

    public static String nextStatus(int attemptsSoFar, boolean delivered) {
        if (delivered) {
            return "SENT";
        }
        return attemptsSoFar + 1 >= MAX_ATTEMPTS ? "FAILED" : "PENDING";
    }

    public static void requireOwnerChat(String configuredChatId, String requestedChatId) {
        if (configuredChatId == null || configuredChatId.isBlank() || !configuredChatId.equals(requestedChatId)) {
            throw new IllegalArgumentException("Telegram chat is not the configured owner");
        }
    }
}
