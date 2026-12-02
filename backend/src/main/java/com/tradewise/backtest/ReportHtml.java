package com.tradewise.backtest;

import java.math.BigDecimal;
import java.util.Map;

/** Minimal server-rendered report. It states costs and bias warnings in plain HTML. */
public final class ReportHtml {

    private ReportHtml() {
    }

    public static String render(BacktestReport report) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Backtest</title></head><body>");
        html.append("<h1>Backtest report</h1>");
        html.append("<p>Cost schedule ").append(esc(report.costScheduleVersion()));
        html.append(report.costsVerified() ? " (verified)." : " (unverified).").append("</p>");
        html.append("<p>Trades ").append(report.tradeCount());
        html.append(". Net P&amp;L ").append(report.netPnl().toPlainString()).append(".</p>");
        html.append("<h2>Slippage sensitivity</h2><ul>");
        for (Map.Entry<String, BigDecimal> entry : report.slippageSensitivity().entrySet()) {
            html.append("<li>").append(esc(entry.getKey())).append("x ")
                    .append(entry.getValue().toPlainString()).append("</li>");
        }
        html.append("</ul><h2>Warnings</h2><ul>");
        for (String warning : report.warnings()) {
            html.append("<li>").append(esc(warning)).append("</li>");
        }
        html.append("</ul><p>Past results are not a promise of profit.</p></body></html>");
        return html.toString();
    }

    private static String esc(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
