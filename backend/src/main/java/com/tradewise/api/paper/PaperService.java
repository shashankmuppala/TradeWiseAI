package com.tradewise.api.paper;

import com.tradewise.analysis.PriceBar;
import com.tradewise.api.analysis.CandleSeriesReader;
import com.tradewise.backtest.BacktestReport.ClosedTrade;
import com.tradewise.common.Interval;
import com.tradewise.paper.PaperBroker;
import com.tradewise.paper.PaperBroker.Outcome;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaperService {

    static final BigDecimal SLIPPAGE = new BigDecimal("0.50");
    static final int QUANTITY = 10;

    private final JdbcClient jdbc;
    private final CandleSeriesReader candles;

    public PaperService(JdbcClient jdbc, CandleSeriesReader candles) {
        this.jdbc = jdbc;
        this.candles = candles;
    }

    @Transactional
    public long take(UUID recommendationId) {
        Recommendation recommendation = jdbc.sql("""
                SELECT instrument_id, decision, entry_price, stop_loss, target_1, created_at
                FROM rec.recommendation WHERE id = :id""")
                .param("id", recommendationId)
                .query((rs, row) -> new Recommendation(rs.getLong("instrument_id"), rs.getString("decision"),
                        rs.getBigDecimal("entry_price"), rs.getBigDecimal("stop_loss"), rs.getBigDecimal("target_1"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!"BUY".equals(recommendation.decision()) || recommendation.stop() == null || recommendation.target() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a buy with a stop and a target can be paper-traded");
        }
        long portfolioId = portfolio();
        List<PriceBar> bars = candles.load(recommendation.instrumentId(), Interval.ONE_DAY, null, true);
        int entryIndex = -1;
        for (int i = 0; i < bars.size(); i++) {
            if (bars.get(i).time().isAfter(recommendation.createdAt())) {
                entryIndex = i;
                break;
            }
        }
        if (entryIndex < 1) {
            return insertPosition(portfolioId, recommendationId, recommendation, "PENDING", null);
        }
        PriceBar signal = bars.get(entryIndex - 1);
        PriceBar entry = bars.get(entryIndex);
        int exitIndex = entryIndex;
        for (int i = entryIndex; i < bars.size(); i++) {
            exitIndex = i;
            if (com.tradewise.backtest.FillSimulator.sell(bars.get(i), recommendation.stop(), recommendation.target(),
                    BigDecimal.ZERO) != null) {
                break;
            }
        }
        if (exitIndex == entryIndex && bars.size() == entryIndex + 1) {
            return insertPosition(portfolioId, recommendationId, recommendation, "OPEN", entry.time());
        }
        ClosedTrade trade = PaperBroker.fill(signal, entry, bars.get(exitIndex), recommendation.stop(),
                recommendation.target(), QUANTITY, SLIPPAGE);
        Outcome outcome = PaperBroker.outcome(trade, recommendation.stop(), bars.subList(entryIndex, exitIndex + 1));
        long positionId = insertPosition(portfolioId, recommendationId, recommendation, "CLOSED", trade.entryTime());
        jdbc.sql("""
                UPDATE paper.position SET closed_at = :closed, exit_reason = :reason WHERE id = :id""")
                .param("closed", Timestamp.from(trade.exitTime()))
                .param("reason", trade.exitReason())
                .param("id", positionId)
                .update();
        insertFill(positionId, trade.entryTime(), trade.entryPrice(), "BUY", trade.buyCharges().total());
        insertFill(positionId, trade.exitTime(), trade.exitPrice(), "SELL", trade.sellCharges().total());
        jdbc.sql("""
                INSERT INTO paper.outcome (recommendation_id, exit_reason, realized_r, mfe, mae, net_pnl)
                VALUES (:id, :reason, :r, :mfe, :mae, :net)""")
                .param("id", recommendationId)
                .param("reason", outcome.exitReason())
                .param("r", outcome.realizedR())
                .param("mfe", outcome.mfe())
                .param("mae", outcome.mae())
                .param("net", outcome.netPnl())
                .update();
        return positionId;
    }

    private long portfolio() {
        return jdbc.sql("SELECT id FROM paper.portfolio ORDER BY id LIMIT 1").query(Long.class).optional()
                .orElseGet(() -> jdbc.sql("""
                        INSERT INTO paper.portfolio (name, starting_capital) VALUES ('default', 500000) RETURNING id""")
                        .query(Long.class).single());
    }

    private long insertPosition(long portfolioId, UUID recommendationId, Recommendation recommendation, String status,
            Instant opened) {
        var query = jdbc.sql("""
                INSERT INTO paper.position
                    (portfolio_id, recommendation_id, instrument_id, status, qty, stop_loss, target, opened_at)
                VALUES (:portfolio, :recommendation, :instrument, :status, :qty, :stop, :target, :opened)
                RETURNING id""")
                .param("portfolio", portfolioId)
                .param("recommendation", recommendationId)
                .param("instrument", recommendation.instrumentId())
                .param("status", status)
                .param("qty", QUANTITY)
                .param("stop", recommendation.stop())
                .param("target", recommendation.target());
        if (opened != null) {
            query = query.param("opened", Timestamp.from(opened));
        } else {
            query = query.param("opened", null);
        }
        return query.query(Long.class).single();
    }

    private void insertFill(long positionId, Instant time, BigDecimal price, String side, BigDecimal charges) {
        jdbc.sql("""
                INSERT INTO paper.fill (position_id, fill_time, price, qty, side, charges, slippage)
                VALUES (:position, :time, :price, :qty, :side, CAST(:charges AS jsonb), :slippage)""")
                .param("position", positionId)
                .param("time", Timestamp.from(time))
                .param("price", price)
                .param("qty", QUANTITY)
                .param("side", side)
                .param("charges", "{\"total\":\"" + charges.toPlainString() + "\"}")
                .param("slippage", SLIPPAGE)
                .update();
    }

    private record Recommendation(long instrumentId, String decision, BigDecimal entry, BigDecimal stop,
            BigDecimal target, Instant createdAt) {
    }
}
