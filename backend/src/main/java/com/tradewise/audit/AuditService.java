package com.tradewise.audit;

import com.tradewise.common.ClockPort;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    private static final long CHAIN_LOCK_KEY = 7_291_004_001L;

    private final JdbcClient jdbc;
    private final ClockPort clock;
    private final AuditHasher hasher;

    AuditService(JdbcClient jdbc, ClockPort clock, AuditHasher hasher) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.hasher = hasher;
    }

    @Transactional
    public void record(AuditEntry entry) {
        // Serialises appends so each row links to the true previous hash.
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", CHAIN_LOCK_KEY).query().listOfRows();

        String prevHash = jdbc.sql("SELECT hash FROM ops.audit_event ORDER BY id DESC LIMIT 1")
                .query(String.class)
                .optional()
                .orElse(AuditHasher.GENESIS_HASH);
        Instant occurredAt = clock.now().truncatedTo(ChronoUnit.MICROS);
        String details = hasher.canonicalDetails(entry.details());
        String hash = hasher.hash(prevHash, occurredAt, entry.actor(), entry.actorName(), entry.eventType(),
                entry.entityType(), entry.entityId(), details);

        jdbc.sql("""
                INSERT INTO ops.audit_event
                    (occurred_at, actor, actor_name, event_type, entity_type, entity_id, details, prev_hash, hash)
                VALUES
                    (:occurredAt, :actor, :actorName, :eventType, :entityType, :entityId, CAST(:details AS jsonb),
                     :prevHash, :hash)
                """)
                .param("occurredAt", occurredAt.atOffset(ZoneOffset.UTC))
                .param("actor", entry.actor().name())
                .param("actorName", entry.actorName())
                .param("eventType", entry.eventType())
                .param("entityType", entry.entityType())
                .param("entityId", entry.entityId())
                .param("details", details)
                .param("prevHash", prevHash)
                .param("hash", hash)
                .update();
    }
}
