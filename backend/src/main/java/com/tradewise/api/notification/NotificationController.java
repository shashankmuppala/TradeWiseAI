package com.tradewise.api.notification;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class NotificationController {

    private final JdbcClient jdbc;

    NotificationController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/v1/notifications")
    List<Map<String, Object>> feed() {
        return jdbc.sql("""
                SELECT id, event_type, status, attempts, body FROM ops.notification ORDER BY id DESC""")
                .query((rs, row) -> Map.<String, Object>of(
                        "id", rs.getLong("id"),
                        "type", rs.getString("event_type"),
                        "status", rs.getString("status"),
                        "attempts", rs.getInt("attempts"),
                        "body", rs.getString("body")))
                .list();
    }
}
