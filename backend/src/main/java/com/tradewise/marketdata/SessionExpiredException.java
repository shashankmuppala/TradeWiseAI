package com.tradewise.marketdata;

public final class SessionExpiredException extends MarketDataException {

    public SessionExpiredException(ProviderKey provider, String message) {
        super(provider, message, null);
    }

    /** Needs a fresh login first, so blind retries are pointless. */
    @Override
    public boolean isRetryable() {
        return false;
    }
}
