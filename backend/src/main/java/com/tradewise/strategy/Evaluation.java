package com.tradewise.strategy;

import com.tradewise.risk.RiskDecision;
import java.math.BigDecimal;
import java.util.List;

public record Evaluation(String decision, String setup, BigDecimal entry, BigDecimal stop, BigDecimal target, int score,
        List<String> reasons, String inputsHash, RiskDecision risk) {
}
