package com.tradewise.risk;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class RiskSchemaIT {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Test
    void aRiskPolicyCannotBeUpdated() {
        assertRejected("""
                INSERT INTO strat.risk_policy_version (version, config, config_hash, status)
                VALUES ('1.0.0', '{}'::jsonb, repeat('a', 64), 'ACTIVE') RETURNING id""",
                "UPDATE strat.risk_policy_version SET status = 'RETIRED' WHERE id = :id");
    }

    @Test
    void aCostScheduleCannotBeDeleted() {
        assertRejected("""
                INSERT INTO strat.cost_schedule_version (version, effective_from, broker_profile, rates)
                VALUES ('1.0.0', DATE '2026-01-01', 'discount', '{}'::jsonb) RETURNING id""",
                "DELETE FROM strat.cost_schedule_version WHERE id = :id");
    }

    private void assertRejected(String insert, String change) {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long id = jdbc.sql(insert).query(Long.class).single();
            assertThatThrownBy(() -> jdbc.sql(change).param("id", id).update()).hasMessageContaining("append-only");
        });
    }
}
