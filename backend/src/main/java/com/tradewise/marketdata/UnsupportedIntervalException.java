package com.tradewise.marketdata;

import com.tradewise.common.Interval;

public final class UnsupportedIntervalException extends MarketDataException {

    public UnsupportedIntervalException(Interval interval) {
        super(null, "Interval not supported by provider: " + interval.code(), null);
    }

    @Override
    public boolean isRetryable() {
        return false;
    }
}
