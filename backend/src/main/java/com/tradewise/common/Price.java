package com.tradewise.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Non-negative INR price stored with four decimal places, matching {@code numeric(14,4)} columns. */
public record Price(BigDecimal value) implements Comparable<Price> {

    public static final int SCALE = 4;

    public Price {
        Objects.requireNonNull(value, "value");
        if (value.signum() < 0) {
            throw new IllegalArgumentException("Price cannot be negative: " + value);
        }
        value = value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public static Price of(String value) {
        return new Price(new BigDecimal(value));
    }

    @Override
    public int compareTo(Price other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value.toPlainString();
    }
}
