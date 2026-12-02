package com.tradewise.api.notification;

import com.tradewise.common.ClockPort;
import com.tradewise.notification.NotificationPolicy;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private final JdbcClient jdbc;
    private final ClockPort clock;

    public NotificationService(JdbcClient jdbc, ClockPort clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public int enqueue(String eventType, String dedupeKey, String body, String decision) {
        if (!NotificationPolicy.mayNotify(decision)) {
            return 0;
        }
        Instant since = clock.now().minus(Duration.ofHours(1));
        boolean duplicate = jdbc.sql("""
                SELECT 1 FROM ops.notification
                WHERE dedupe_key = :key AND created_at > :since""")
                .param("key", dedupeKey)
                .param("since", Timestamp.from(since))
                .query(Integer.class).optional().isPresent();
        if (duplicate) {
            return 0;
        }
        jdbc.sql("""
                INSERT INTO ops.notification (event_type, dedupe_key, body, status)
                VALUES (:type, :key, :body, 'PENDING')""")
                .param("type", eventType)
                .param("key", dedupeKey)
                .param("body", body)
                .update();
        return 1;
    }

    @Transactional
    public int dispatch(boolean deliver) {
        if (NotificationPolicy.inQuietHours(clock.nowInMarketZone())) {
            return 0;
        }
        List<Pending> pending = jdbc.sql("""
                SELECT id, attempts FROM ops.notification WHERE status = 'PENDING' ORDER BY id""")
                .query((rs, row) -> new Pending(rs.getLong("id"), rs.getInt("attempts")))
                .list();
        for (Pending row : pending) {
            String status = NotificationPolicy.nextStatus(row.attempts(), deliver);
            jdbc.sql("""
                    UPDATE ops.notification
                    SET status = :status, attempts = attempts + 1, updated_at = :now
                    WHERE id = :id""")
                    .param("status", status)
                    .param("now", Timestamp.from(clock.now()))
                    .param("id", row.id())
                    .update();
        }
        return pending.size();
    }

    private record Pending(long id, int attempts) {
    }
}
