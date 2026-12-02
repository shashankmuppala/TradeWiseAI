package com.tradewise.marketdata;

public final class ProviderUnavailableException extends MarketDataException {

    public ProviderUnavailableException(ProviderKey provider, String message, Throwable cause) {
        super(provider, message, cause);
    }

    @Override
    public boolean isRetryable() {
        return true;
    }
}
