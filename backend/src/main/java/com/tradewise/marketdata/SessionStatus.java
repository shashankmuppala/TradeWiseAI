package com.tradewise.marketdata;

import java.time.Instant;

/**
 * @param expiresAt null when there is no session
 */
public record SessionStatus(boolean active, Instant expiresAt) {

    public static SessionStatus none() {
        return new SessionStatus(false, null);
    }

    public boolean isActiveAt(Instant now) {
        return active && expiresAt != null && now.isBefore(expiresAt);
    }
}
