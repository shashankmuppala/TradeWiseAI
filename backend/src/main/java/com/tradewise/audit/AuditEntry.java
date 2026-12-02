package com.tradewise.audit;

import java.util.Map;
import java.util.Objects;

/**
 * An event to append to the audit trail. Details are string key/value pairs so the stored JSON can be
 * re-canonicalised exactly when the hash chain is verified.
 */
public record AuditEntry(
        AuditActor actor,
        String actorName,
        String eventType,
        String entityType,
        String entityId,
        Map<String, String> details) {

    public AuditEntry {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(eventType, "eventType");
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public static AuditEntry system(String eventType, Map<String, String> details) {
        return new AuditEntry(AuditActor.SYSTEM, null, eventType, null, null, details);
    }

    public static AuditEntry user(String username, String eventType, Map<String, String> details) {
        return new AuditEntry(AuditActor.USER, username, eventType, null, null, details);
    }
}
