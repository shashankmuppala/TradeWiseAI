package com.tradewise.marketdata;

/** The provider answered, but with an error code or a body that cannot be mapped. */
public final class ProviderResponseException extends MarketDataException {

    private final String providerErrorCode;

    public ProviderResponseException(ProviderKey provider, String providerErrorCode, String message, Throwable cause) {
        super(provider, message, cause);
        this.providerErrorCode = providerErrorCode;
    }

    /** Null when the body could not be parsed at all. */
    public String providerErrorCode() {
        return providerErrorCode;
    }

    @Override
    public boolean isRetryable() {
        return false;
    }
}
