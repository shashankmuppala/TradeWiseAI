package com.tradewise.api.backtest;

import com.tradewise.analysis.PriceBar;
import com.tradewise.api.analysis.CandleSeriesReader;
import com.tradewise.backtest.BacktestEngine;
import com.tradewise.backtest.BacktestEngine.Series;
import com.tradewise.backtest.BacktestReport;
import com.tradewise.backtest.BacktestReport.ClosedTrade;
import com.tradewise.backtest.BacktestReport.EquityPoint;
import com.tradewise.backtest.BacktestReport.Fold;
import com.tradewise.backtest.RunConfig;
import com.tradewise.common.Interval;
import com.tradewise.risk.Style;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BacktestService {

    private final JdbcClient jdbc;
    private final CandleSeriesReader candles;

    public BacktestService(JdbcClient jdbc, CandleSeriesReader candles) {
        this.jdbc = jdbc;
        this.candles = candles;
    }

    @Transactional
    public long start(Style style, List<Long> instrumentIds) {
        long id = jdbc.sql("""
                INSERT INTO bt.backtest_run
                    (style, universe_mode, cost_schedule_version, costs_verified, slippage, status)
                VALUES (:style, 'CURRENT_CONSTITUENTS', :cost, false, 0.50, 'RUNNING')
                RETURNING id""")
                .param("style", style.name())
                .param("cost", RunConfig.COST_SCHEDULE)
                .query(Long.class).single();
        List<Series> universe = new ArrayList<>();
        for (Long instrumentId : instrumentIds) {
            List<PriceBar> bars = candles.load(instrumentId, Interval.ONE_DAY, null, true);
            universe.add(new Series(instrumentId, bars));
        }
        BacktestReport report = BacktestEngine.run(universe, RunConfig.swing().withStyle(style));
        store(id, report);
        return id;
    }

    private void store(long id, BacktestReport report) {
        jdbc.sql("""
                UPDATE bt.backtest_run
                SET status = 'DONE', metrics = CAST(:metrics AS jsonb), warnings = CAST(:warnings AS jsonb),
                    finished_at = now()
                WHERE id = :id""")
                .param("id", id)
                .param("metrics", metrics(report))
                .param("warnings", jsonArray(report.warnings()))
                .update();
        for (Fold fold : report.folds()) {
            jdbc.sql("""
                    INSERT INTO bt.backtest_fold (run_id, fold_no, kind, trade_count, net_pnl)
                    VALUES (:run, :no, :kind, :count, :net)""")
                    .param("run", id)
                    .param("no", fold.foldNo())
                    .param("kind", fold.kind())
                    .param("count", fold.tradeCount())
                    .param("net", fold.netPnl())
                    .update();
        }
        for (ClosedTrade trade : report.trades()) {
            jdbc.sql("""
                    INSERT INTO bt.backtest_trade
                        (run_id, instrument_id, entry_time, entry_price, exit_time, exit_price, qty, gross_pnl,
                         charges, slippage_cost, net_pnl, exit_reason, fold_kind)
                    VALUES (:run, :instrument, :entryTime, :entry, :exitTime, :exit, :qty, :gross,
                            CAST(:charges AS jsonb), :slip, :net, :reason, :fold)""")
                    .param("run", id)
                    .param("instrument", trade.instrumentId())
                    .param("entryTime", Timestamp.from(trade.entryTime()))
                    .param("entry", trade.entryPrice())
                    .param("exitTime", Timestamp.from(trade.exitTime()))
                    .param("exit", trade.exitPrice())
                    .param("qty", trade.quantity())
                    .param("gross", trade.grossPnl())
                    .param("charges", charges(trade))
                    .param("slip", trade.slippageCost())
                    .param("net", trade.netPnl())
                    .param("reason", trade.exitReason())
                    .param("fold", trade.fold())
                    .update();
        }
        java.time.Instant previous = null;
        for (EquityPoint point : report.equity()) {
            java.time.Instant ts = point.time();
            if (previous != null && !ts.isAfter(previous)) {
                ts = previous.plusMillis(1);
            }
            previous = ts;
            jdbc.sql("""
                    INSERT INTO bt.backtest_equity (run_id, ts, equity, drawdown)
                    VALUES (:run, :ts, :equity, :drawdown)""")
                    .param("run", id)
                    .param("ts", Timestamp.from(ts))
                    .param("equity", point.equity())
                    .param("drawdown", point.drawdown())
                    .update();
        }
    }

    private static String metrics(BacktestReport report) {
        return "{\"tradeCount\":" + report.tradeCount()
                + ",\"netPnl\":\"" + report.netPnl().toPlainString() + "\""
                + ",\"grossPnl\":\"" + report.grossPnl().toPlainString() + "\""
                + ",\"charges\":\"" + report.charges().toPlainString() + "\""
                + ",\"costSchedule\":\"" + report.costScheduleVersion() + "\""
                + ",\"costsVerified\":" + report.costsVerified()
                + ",\"sensitivity\":{" + sensitivity(report) + "}}";
    }

    private static String sensitivity(BacktestReport report) {
        StringBuilder json = new StringBuilder();
        report.slippageSensitivity().forEach((factor, pnl) -> {
            if (json.length() > 0) {
                json.append(',');
            }
            json.append('"').append(factor).append("\":\"").append(pnl.toPlainString()).append('"');
        });
        return json.toString();
    }

    private static String charges(ClosedTrade trade) {
        return "{\"buy\":\"" + trade.buyCharges().total().toPlainString()
                + "\",\"sell\":\"" + trade.sellCharges().total().toPlainString()
                + "\",\"sttBuy\":\"" + trade.buyCharges().stt().toPlainString()
                + "\",\"sttSell\":\"" + trade.sellCharges().stt().toPlainString()
                + "\",\"dp\":\"" + trade.sellCharges().dp().toPlainString() + "\"}";
    }

    private static String jsonArray(List<String> values) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append('"').append(values.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return json.append(']').toString();
    }
}
