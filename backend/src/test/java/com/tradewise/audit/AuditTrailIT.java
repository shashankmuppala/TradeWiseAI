package com.tradewise.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.IntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class AuditTrailIT {

    @Autowired
    AuditService audit;

    @Autowired
    AuditChainVerifier verifier;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transactions;

    @BeforeEach
    void appendEvents() {
        audit.record(AuditEntry.system("TEST_EVENT", Map.of("b", "2", "a", "1")));
        audit.record(new AuditEntry(AuditActor.USER, "owner", "TEST_CONFIG_CHANGE", "risk_policy", "1.0.0",
                Map.of("field", "riskPerTradePct", "old", "1.0", "new", "0.5")));
    }

    @Test
    void chainLinksEachRowToThePreviousHash() {
        AuditChainVerification result = verifier.verify();

        assertThat(result.valid()).as(result.problem()).isTrue();
        assertThat(result.rowsChecked()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void rejectsUpdates() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE ops.audit_event SET event_type = 'X'").update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void rejectsDeletes() {
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ops.audit_event").update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void rejectsTruncate() {
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE ops.audit_event").update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void detectsATamperedRow() {
        long targetId = jdbc.sql("SELECT max(id) FROM ops.audit_event WHERE event_type = 'TEST_CONFIG_CHANGE'")
                .query(Long.class).single();

        // A database superuser can bypass the trigger; the hash chain is what exposes that.
        // Everything here, including the trigger change, is rolled back.
        AuditChainVerification result = transactions.execute(status -> {
            jdbc.sql("ALTER TABLE ops.audit_event DISABLE TRIGGER audit_event_append_only").update();
            jdbc.sql("UPDATE ops.audit_event SET details = jsonb_set(details, '{new}', '\"2.0\"') WHERE id = :id")
                    .param("id", targetId)
                    .update();
            AuditChainVerification tampered = verifier.verify();
            status.setRollbackOnly();
            return tampered;
        });

        assertThat(result.valid()).isFalse();
        assertThat(result.firstBrokenId()).isEqualTo(targetId);
        assertThat(verifier.verify().valid()).isTrue();
    }
}
