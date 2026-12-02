package com.tradewise.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Illustrative discount-broker rates from the planning notes. Results stay labelled unverified until the user checks
 * them against a contract note.
 */
public final class ChargeCalculator {

    private static final BigDecimal DELIVERY_STT = new BigDecimal("0.001");
    private static final BigDecimal INTRADAY_STT = new BigDecimal("0.00025");
    private static final BigDecimal EXCHANGE = new BigDecimal("0.00003");
    private static final BigDecimal SEBI_PER_RUPEE = new BigDecimal("0.000001");
    private static final BigDecimal GST = new BigDecimal("0.18");
    private static final BigDecimal STAMP_DELIVERY = new BigDecimal("0.00015");
    private static final BigDecimal STAMP_INTRADAY = new BigDecimal("0.00003");
    private static final BigDecimal INTRADAY_BROKERAGE_CAP = new BigDecimal("20");
    private static final BigDecimal INTRADAY_BROKERAGE_RATE = new BigDecimal("0.0003");
    private static final BigDecimal DP = new BigDecimal("15");
    private static final int SCALE = 4;

    private ChargeCalculator() {
    }

    public record Breakdown(BigDecimal brokerage, BigDecimal stt, BigDecimal exchange, BigDecimal sebi, BigDecimal gst,
            BigDecimal stamp, BigDecimal dp, BigDecimal total) {
    }

    public static Breakdown fill(boolean delivery, boolean buy, BigDecimal price, long quantity, boolean chargeDp) {
        BigDecimal turnover = price.multiply(BigDecimal.valueOf(quantity));
        BigDecimal brokerage = delivery ? BigDecimal.ZERO
                : turnover.multiply(INTRADAY_BROKERAGE_RATE).min(INTRADAY_BROKERAGE_CAP);
        BigDecimal stt = delivery ? turnover.multiply(DELIVERY_STT)
                : (buy ? BigDecimal.ZERO : turnover.multiply(INTRADAY_STT));
        BigDecimal exchange = turnover.multiply(EXCHANGE);
        BigDecimal sebi = turnover.multiply(SEBI_PER_RUPEE);
        BigDecimal gst = brokerage.add(exchange).add(sebi).multiply(GST);
        BigDecimal stamp = buy ? turnover.multiply(delivery ? STAMP_DELIVERY : STAMP_INTRADAY) : BigDecimal.ZERO;
        BigDecimal dp = delivery && !buy && chargeDp ? DP.add(DP.multiply(GST)) : BigDecimal.ZERO;
        BigDecimal total = money(brokerage).add(money(stt)).add(money(exchange)).add(money(sebi)).add(money(gst))
                .add(money(stamp)).add(money(dp));
        return new Breakdown(money(brokerage), money(stt), money(exchange), money(sebi), money(gst), money(stamp),
                money(dp), total);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
