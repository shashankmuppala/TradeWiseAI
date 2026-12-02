package com.tradewise.risk;

import java.math.BigDecimal;

/**
 * A long-only idea. {@code score} is accepted so a caller can prove a high score does not change the decision; the
 * engine never reads it.
 */
public record TradeProposal(Style style, BigDecimal entry, BigDecimal stop, BigDecimal target, String sector, int score) {
}
