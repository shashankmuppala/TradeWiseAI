package com.tradewise.ai;

import java.math.BigDecimal;
import java.util.List;

/** Facts an explanation is allowed to mention. The model is not a source of prices. */
public record Snapshot(String decision, List<String> reasons, BigDecimal entry, BigDecimal stop, BigDecimal target,
        String news) {

    public List<BigDecimal> prices() {
        return List.of(entry, stop, target);
    }
}
