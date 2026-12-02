package com.tradewise.api.backtest;

import com.tradewise.risk.Style;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class BacktestController {

    private final BacktestService backtests;
    private final JdbcClient jdbc;

    BacktestController(BacktestService backtests, JdbcClient jdbc) {
        this.backtests = backtests;
        this.jdbc = jdbc;
    }

    record StartBody(@NotNull String style, @NotEmpty List<Long> instrumentIds) {
    }

    @PostMapping("/api/v1/backtests")
    ResponseEntity<Map<String, Object>> start(@RequestBody StartBody body) {
        long id = backtests.start(Style.valueOf(body.style()), body.instrumentIds());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("backtestId", id));
    }

    @GetMapping("/api/v1/backtests")
    List<Map<String, Object>> list() {
        return jdbc.sql("""
                SELECT id, style, status, universe_mode, cost_schedule_version, costs_verified
                FROM bt.backtest_run ORDER BY id DESC""")
                .query((rs, row) -> Map.<String, Object>of(
                        "id", rs.getLong("id"),
                        "style", rs.getString("style"),
                        "status", rs.getString("status"),
                        "universeMode", rs.getString("universe_mode"),
                        "costScheduleVersion", rs.getString("cost_schedule_version"),
                        "costsVerified", rs.getBoolean("costs_verified")))
                .list();
    }

    @GetMapping("/api/v1/backtests/{id}")
    Map<String, Object> one(@PathVariable long id) {
        return jdbc.sql("""
                SELECT id, style, status, metrics::text AS metrics, warnings::text AS warnings,
                       cost_schedule_version, costs_verified, universe_mode
                FROM bt.backtest_run WHERE id = :id""")
                .param("id", id)
                .query((rs, row) -> Map.<String, Object>of(
                        "id", rs.getLong("id"),
                        "style", rs.getString("style"),
                        "status", rs.getString("status"),
                        "metrics", rs.getString("metrics"),
                        "warnings", rs.getString("warnings"),
                        "costScheduleVersion", rs.getString("cost_schedule_version"),
                        "costsVerified", rs.getBoolean("costs_verified"),
                        "universeMode", rs.getString("universe_mode")))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/api/v1/backtests/{id}/trades")
    List<Map<String, Object>> trades(@PathVariable long id) {
        require(id);
        return jdbc.sql("""
                SELECT instrument_id, qty, net_pnl, exit_reason, fold_kind, charges::text AS charges
                FROM bt.backtest_trade WHERE run_id = :id ORDER BY entry_time""")
                .param("id", id)
                .query((rs, row) -> Map.<String, Object>of(
                        "instrumentId", rs.getLong("instrument_id"),
                        "quantity", rs.getInt("qty"),
                        "netPnl", rs.getBigDecimal("net_pnl"),
                        "exitReason", rs.getString("exit_reason"),
                        "fold", rs.getString("fold_kind"),
                        "charges", rs.getString("charges")))
                .list();
    }

    @GetMapping("/api/v1/backtests/{id}/equity")
    List<Map<String, Object>> equity(@PathVariable long id) {
        require(id);
        return jdbc.sql("SELECT equity, drawdown FROM bt.backtest_equity WHERE run_id = :id ORDER BY ts")
                .param("id", id)
                .query((rs, row) -> Map.<String, Object>of(
                        "equity", rs.getBigDecimal("equity"),
                        "drawdown", rs.getBigDecimal("drawdown")))
                .list();
    }

    @GetMapping(value = "/api/v1/backtests/{id}/report", produces = MediaType.TEXT_HTML_VALUE)
    String report(@PathVariable long id) {
        Map<String, Object> row = one(id);
        String warnings = String.valueOf(row.get("warnings"));
        String metrics = String.valueOf(row.get("metrics"));
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Backtest ")
                .append(id).append("</title></head><body>");
        html.append("<h1>Backtest ").append(id).append("</h1>");
        html.append("<p>Cost schedule ").append(row.get("costScheduleVersion"));
        html.append(Boolean.TRUE.equals(row.get("costsVerified")) ? " (verified)." : " (unverified).").append("</p>");
        html.append("<p>Universe ").append(row.get("universeMode")).append(".</p>");
        html.append("<pre>").append(metrics).append("</pre>");
        html.append("<pre>").append(warnings).append("</pre>");
        html.append("<p>Past results are not a promise of profit.</p></body></html>");
        return html.toString();
    }

    @PostMapping("/api/v1/backtests/{id}/cancel")
    Map<String, String> cancel(@PathVariable long id) {
        require(id);
        int updated = jdbc.sql("""
                UPDATE bt.backtest_run SET status = 'CANCELLED'
                WHERE id = :id AND status = 'RUNNING'""")
                .param("id", id).update();
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The run is not waiting");
        }
        return Map.of("status", "CANCELLED");
    }

    private void require(long id) {
        boolean present = jdbc.sql("SELECT 1 FROM bt.backtest_run WHERE id = :id").param("id", id)
                .query(Integer.class).optional().isPresent();
        if (!present) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

}
