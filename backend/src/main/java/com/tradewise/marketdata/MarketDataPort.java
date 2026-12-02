package com.tradewise.marketdata;

import java.util.List;
import java.util.stream.Stream;

/**
 * Read-only access to one provider's market data. Implementations never call order, GTT, holdings, or
 * position endpoints.
 */
public interface MarketDataPort {

    ProviderKey providerKey();

    ProviderCapabilities capabilities();

    /** Cash equities and indices on supported exchanges; derivatives and other segments are filtered out. */
    Stream<ProviderInstrument> instruments();

    /**
     * Bars whose open time lies in {@code [from, to)}. The span must not exceed
     * {@link ProviderCapabilities#maxSpan}; callers are responsible for chunking and rate limiting.
     *
     * @throws RateLimitedException when the provider rejects the request for exceeding its limits
     * @throws SessionExpiredException when the provider session is missing or no longer valid
     * @throws ProviderUnavailableException on network errors and 5xx responses
     * @throws ProviderResponseException when the response cannot be parsed
     */
    List<RawCandle> candles(CandleRequest request);
}
