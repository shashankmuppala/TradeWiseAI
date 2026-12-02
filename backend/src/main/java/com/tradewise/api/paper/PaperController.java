package com.tradewise.api.paper;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PaperController {

    private final PaperService paper;
    private final JdbcClient jdbc;

    PaperController(PaperService paper, JdbcClient jdbc) {
        this.paper = paper;
        this.jdbc = jdbc;
    }

    record TakeBody(@NotNull UUID recommendationId) {
    }

    @PostMapping("/api/v1/paper/positions")
    ResponseEntity<Map<String, Object>> take(@RequestBody TakeBody body) {
        long id = paper.take(body.recommendationId());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("positionId", id));
    }

    @GetMapping("/api/v1/paper/positions")
    List<Map<String, Object>> positions() {
        return jdbc.sql("""
                SELECT id, status, exit_reason, qty FROM paper.position ORDER BY id""")
                .query((rs, row) -> Map.<String, Object>of(
                        "id", rs.getLong("id"),
                        "status", rs.getString("status"),
                        "exitReason", rs.getString("exit_reason") == null ? "" : rs.getString("exit_reason"),
                        "quantity", rs.getInt("qty")))
                .list();
    }

    @GetMapping("/api/v1/paper/performance")
    Map<String, Object> performance() {
        List<Bucket> rows = jdbc.sql("""
                SELECT r.score, o.net_pnl
                FROM paper.outcome o
                JOIN rec.recommendation r ON r.id = o.recommendation_id""")
                .query((rs, row) -> new Bucket(rs.getBigDecimal("score"), rs.getBigDecimal("net_pnl")))
                .list();
        BigDecimal net = BigDecimal.ZERO;
        int low = 0;
        int mid = 0;
        int high = 0;
        for (Bucket row : rows) {
            net = net.add(row.net());
            int score = row.score() == null ? 0 : row.score().intValue();
            if (score < 50) {
                low++;
            } else if (score < 70) {
                mid++;
            } else {
                high++;
            }
        }
        return Map.of("trades", rows.size(), "netPnl", net, "buckets",
                List.of(Map.of("bucket", "0-49", "count", low), Map.of("bucket", "50-69", "count", mid),
                        Map.of("bucket", "70-100", "count", high)));
    }

    private record Bucket(BigDecimal score, BigDecimal net) {
    }
}
