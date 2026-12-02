package com.tradewise.risk;

import java.math.BigDecimal;
import java.util.List;

public record RiskDecision(boolean approved, int quantity, BigDecimal riskAmount, BigDecimal positionValue,
        List<CheckResult> checks) {

    public boolean failed(String code) {
        return checks.stream().anyMatch(check -> check.code().equals(code) && !check.passed());
    }
}
