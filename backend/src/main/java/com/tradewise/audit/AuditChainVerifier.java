package com.tradewise.audit;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditChainVerifier {

    private final JdbcClient jdbc;
    private final AuditHasher hasher;

    AuditChainVerifier(JdbcClient jdbc, AuditHasher hasher) {
        this.jdbc = jdbc;
        this.hasher = hasher;
    }

    @Transactional(readOnly = true)
    public AuditChainVerification verify() {
        String expectedPrev = AuditHasher.GENESIS_HASH;
        long checked = 0;
        try (Stream<StoredRow> rows = jdbc.sql("""
                SELECT id, occurred_at, actor, actor_name, event_type, entity_type, entity_id,
                       details::text AS details, prev_hash, hash
                FROM ops.audit_event ORDER BY id
                """)
                .query((rs, rowNum) -> new StoredRow(
                        rs.getLong("id"),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                        AuditActor.valueOf(rs.getString("actor")),
                        rs.getString("actor_name"),
                        rs.getString("event_type"),
                        rs.getString("entity_type"),
                        rs.getString("entity_id"),
                        rs.getString("details"),
                        rs.getString("prev_hash"),
                        rs.getString("hash")))
                .stream()) {
            for (StoredRow row : (Iterable<StoredRow>) rows::iterator) {
                if (!row.prevHash().equals(expectedPrev)) {
                    return AuditChainVerification.broken(checked, row.id(), "prev_hash does not match previous row");
                }
                String recomputed = hasher.hash(row.prevHash(), row.occurredAt(), row.actor(), row.actorName(),
                        row.eventType(), row.entityType(), row.entityId(),
                        hasher.canonicalDetailsFromStoredJson(row.details()));
                if (!recomputed.equals(row.hash())) {
                    return AuditChainVerification.broken(checked, row.id(), "row content does not match its hash");
                }
                expectedPrev = row.hash();
                checked++;
            }
        }
        return AuditChainVerification.ok(checked);
    }

    private record StoredRow(long id, Instant occurredAt, AuditActor actor, String actorName, String eventType,
            String entityType, String entityId, String details, String prevHash, String hash) {
    }
}
