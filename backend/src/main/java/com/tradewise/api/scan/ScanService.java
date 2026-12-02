package com.tradewise.api.scan;

import com.tradewise.analysis.PriceBar;
import com.tradewise.api.analysis.CandleSeriesReader;
import com.tradewise.audit.AuditEntry;
import com.tradewise.audit.AuditService;
import com.tradewise.common.Interval;
import com.tradewise.risk.Style;
import com.tradewise.strategy.Evaluation;
import com.tradewise.strategy.ScanRequest;
import com.tradewise.strategy.StrategyEvaluator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScanService {

    private final JdbcClient jdbc;
    private final CandleSeriesReader candles;
    private final AuditService audit;

    public ScanService(JdbcClient jdbc, CandleSeriesReader candles, AuditService audit) {
        this.jdbc = jdbc;
        this.candles = candles;
        this.audit = audit;
    }

    @Transactional
    public long scan(Style style, List<Long> instrumentIds) {
        long runId = jdbc.sql("""
                INSERT INTO rec.scan_run (style, as_of, status) VALUES (:style, now(), 'RUNNING') RETURNING id""")
                .param("style", style.name()).query(Long.class).single();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (long instrumentId : instrumentIds) {
            List<PriceBar> bars = candles.load(instrumentId, Interval.ONE_DAY, null, true);
            Evaluation evaluation = StrategyEvaluator.evaluate(ScanRequest.technical(style, bars));
            UUID id = UUID.randomUUID();
            jdbc.sql("""
                    INSERT INTO rec.recommendation
                        (id, scan_run_id, instrument_id, style, decision, setup_code, entry_price, stop_loss, target_1,
                         score, no_trade_reasons, inputs_hash)
                    VALUES (:id, :run, :instrument, :style, :decision, :setup, :entry, :stop, :target, :score,
                            CAST(:reasons AS jsonb), :hash)""")
                    .param("id", id)
                    .param("run", runId)
                    .param("instrument", instrumentId)
                    .param("style", style.name())
                    .param("decision", evaluation.decision())
                    .param("setup", evaluation.setup())
                    .param("entry", evaluation.entry())
                    .param("stop", evaluation.stop())
                    .param("target", evaluation.target())
                    .param("score", evaluation.score())
                    .param("reasons", toJson(evaluation.reasons()))
                    .param("hash", evaluation.inputsHash())
                    .update();
            if (evaluation.risk() != null) {
                jdbc.sql("""
                        INSERT INTO rec.risk_decision (recommendation_id, approved, checks, position_value, risk_amount)
                        VALUES (:id, :approved, CAST(:checks AS jsonb), :value, :risk)""")
                        .param("id", id)
                        .param("approved", evaluation.risk().approved())
                        .param("checks", checksJson(evaluation))
                        .param("value", evaluation.risk().positionValue())
                        .param("risk", evaluation.risk().riskAmount())
                        .update();
            }
            String key = "NO_TRADE".equals(evaluation.decision()) ? evaluation.reasons().getFirst() : "BUY";
            counts.merge(key, 1, Integer::sum);
        }
        jdbc.sql("""
                UPDATE rec.scan_run SET status = 'DONE', finished_at = now(), summary = CAST(:summary AS jsonb)
                WHERE id = :id""")
                .param("summary", toJsonCounts(counts)).param("id", runId).update();
        audit.record(AuditEntry.system("SCAN", Map.of("scanRunId", Long.toString(runId), "style", style.name())));
        return runId;
    }

    private static String checksJson(Evaluation evaluation) {
        StringBuilder json = new StringBuilder("[");
        for (var check : evaluation.risk().checks()) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append("{\"code\":\"").append(check.code()).append("\",\"passed\":").append(check.passed()).append('}');
        }
        return json.append(']').toString();
    }

    private static String toJson(List<String> reasons) {
        return reasons.stream().map(reason -> "\"" + reason + "\"").reduce((left, right) -> left + "," + right)
                .map(body -> "[" + body + "]").orElse("[]");
    }

    private static String toJsonCounts(Map<String, Integer> counts) {
        StringBuilder json = new StringBuilder("{");
        counts.forEach((key, value) -> {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append('"').append(key).append("\":").append(value);
        });
        return json.append('}').toString();
    }
}
