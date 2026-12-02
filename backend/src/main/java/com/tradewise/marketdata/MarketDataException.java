package com.tradewise.marketdata;

public abstract sealed class MarketDataException extends RuntimeException
        permits RateLimitedException, SessionExpiredException, ProviderUnavailableException,
                ProviderResponseException, UnsupportedIntervalException {

    private final ProviderKey provider;

    protected MarketDataException(ProviderKey provider, String message, Throwable cause) {
        super(message, cause);
        this.provider = provider;
    }

    /** Null when the failure is not tied to a specific provider. */
    public ProviderKey provider() {
        return provider;
    }

    /** Whether retrying the same request later can succeed without user action. */
    public abstract boolean isRetryable();
}
