package com.tradewise.marketdata.limit;

import com.tradewise.marketdata.MarketDataException;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.ProviderUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * Retries retryable provider failures with exponential backoff, then fails fast while the circuit is open.
 * Session expiry and malformed responses are not retried: repeating them cannot succeed.
 */
public final class ProviderCallGuard {

    private final Retry retry;
    private final CircuitBreaker circuitBreaker;

    public ProviderCallGuard(RetryConfig retryConfig, CircuitBreakerConfig circuitBreakerConfig) {
        this.retry = Retry.of("provider", retryConfig);
        this.circuitBreaker = CircuitBreaker.of("provider", circuitBreakerConfig);
    }

    public static ProviderCallGuard production() {
        RetryConfig retry = RetryConfig.custom()
                .maxAttempts(4)
                .intervalFunction(io.github.resilience4j.core.IntervalFunction.ofExponentialBackoff(
                        Duration.ofMillis(500), 2.0))
                .retryOnException(ProviderCallGuard::retryable)
                .failAfterMaxAttempts(true)
                .build();
        CircuitBreakerConfig circuit = CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(8)
                .minimumNumberOfCalls(4)
                .waitDurationInOpenState(Duration.ofMinutes(1))
                .permittedNumberOfCallsInHalfOpenState(1)
                .recordException(ProviderCallGuard::retryable)
                .build();
        return new ProviderCallGuard(retry, circuit);
    }

    public <T> T call(ProviderKey provider, Supplier<T> action) {
        Supplier<T> guarded = CircuitBreaker.decorateSupplier(circuitBreaker, action::get);
        try {
            return Retry.decorateSupplier(retry, guarded).get();
        } catch (CallNotPermittedException e) {
            throw new ProviderUnavailableException(provider, "Provider circuit is open; calls are paused", e);
        }
    }

    private static boolean retryable(Throwable error) {
        return error instanceof MarketDataException market && market.isRetryable();
    }
}
