package com.tradewise.risk;

public record CheckResult(String code, boolean passed, String observed, String limit, Integer sizeCap) {
}
