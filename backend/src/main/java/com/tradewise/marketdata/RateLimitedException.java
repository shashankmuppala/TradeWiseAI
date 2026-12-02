package com.tradewise.marketdata;

public final class RateLimitedException extends MarketDataException {

    public RateLimitedException(ProviderKey provider, String message) {
        super(provider, message, null);
    }

    @Override
    public boolean isRetryable() {
        return true;
    }
}
