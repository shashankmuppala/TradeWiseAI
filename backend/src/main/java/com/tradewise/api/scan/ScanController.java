package com.tradewise.api.scan;

import com.tradewise.risk.Style;
import com.tradewise.strategy.StrategyConfig;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ScanController {

    private final ScanService scans;
    private final JdbcClient jdbc;

    ScanController(ScanService scans, JdbcClient jdbc) {
        this.scans = scans;
        this.jdbc = jdbc;
    }

    record ScanBody(@NotNull String style, @NotEmpty List<Long> instrumentIds) {
    }

    @PostMapping("/api/v1/scans")
    ResponseEntity<Map<String, Object>> start(@RequestBody ScanBody body) {
        Style style = Style.valueOf(body.style());
        long id = scans.scan(style, body.instrumentIds());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("scanRunId", id));
    }

    @GetMapping("/api/v1/scans")
    List<Map<String, Object>> list() {
        return jdbc.sql("SELECT id, style, status, summary::text AS summary FROM rec.scan_run ORDER BY id DESC")
                .query((rs, row) -> Map.<String, Object>of("id", rs.getLong("id"), "style", rs.getString("style"),
                        "status", rs.getString("status"), "summary", rs.getString("summary")))
                .list();
    }

    @GetMapping("/api/v1/scans/{id}")
    Map<String, Object> one(@PathVariable long id) {
        return list().stream().filter(run -> ((Number) run.get("id")).longValue() == id).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/api/v1/strategies")
    List<Map<String, String>> strategies() {
        return List.of(
                Map.of("code", "SWING_PULLBACK", "style", "SWING", "mode", "TECHNICAL_ONLY"),
                Map.of("code", "LONG_TERM_CORE", "style", "LONG_TERM", "mode", "TECHNICAL_ONLY"));
    }

    @PostMapping("/api/v1/strategies/{code}/versions")
    Map<String, String> draft(@PathVariable String code, @RequestBody String config) {
        return Map.of("code", code, "configHash", StrategyConfig.hash(config));
    }

    @GetMapping("/api/v1/recommendations")
    List<Map<String, Object>> recommendations(@RequestParam(required = false) String style) {
        String filter = style == null ? "" : " WHERE style = :style";
        var query = jdbc.sql("""
                SELECT id::text AS id, instrument_id, style, decision, score, no_trade_reasons::text AS reasons, inputs_hash
                FROM rec.recommendation""" + filter + " ORDER BY created_at DESC");
        if (style != null) {
            query = query.param("style", style);
        }
        return query.query((rs, row) -> Map.<String, Object>of(
                "id", rs.getString("id"),
                "instrumentId", rs.getLong("instrument_id"),
                "style", rs.getString("style"),
                "decision", rs.getString("decision"),
                "score", rs.getBigDecimal("score"),
                "reasons", rs.getString("reasons"),
                "inputsHash", rs.getString("inputs_hash"))).list();
    }
}
