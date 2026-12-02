package com.tradewise.marketdata.limit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.ProviderUnavailableException;
import com.tradewise.marketdata.RateLimitedException;
import com.tradewise.marketdata.SessionExpiredException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.RetryConfig;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ProviderCallGuardTest {

    private final ProviderCallGuard guard = new ProviderCallGuard(
            RetryConfig.custom().maxAttempts(3).waitDuration(Duration.ofMillis(1))
                    .retryOnException(error -> error instanceof RateLimitedException)
                    .failAfterMaxAttempts(true).build(),
            CircuitBreakerConfig.custom().failureRateThreshold(50).slidingWindowSize(4).minimumNumberOfCalls(4)
                    .waitDurationInOpenState(Duration.ofMinutes(1))
                    .recordException(error -> error instanceof RateLimitedException).build());

    @Test
    void retriesARateLimitThenReturnsTheValue() {
        AtomicInteger calls = new AtomicInteger();

        String value = guard.call(ProviderKey.ANGEL_ONE, () -> {
            if (calls.incrementAndGet() < 3) {
                throw new RateLimitedException(ProviderKey.ANGEL_ONE, "slow down");
            }
            return "ok";
        });

        assertThat(value).isEqualTo("ok");
        assertThat(calls).hasValue(3);
    }

    @Test
    void doesNotRetryASessionExpiry() {
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> guard.call(ProviderKey.ANGEL_ONE, () -> {
            calls.incrementAndGet();
            throw new SessionExpiredException(ProviderKey.ANGEL_ONE, "expired");
        })).isInstanceOf(SessionExpiredException.class);
        assertThat(calls).hasValue(1);
    }

    @Test
    void opensTheCircuitAndStopsCalling() {
        ProviderCallGuard once = new ProviderCallGuard(
                RetryConfig.custom().maxAttempts(1).retryOnException(error -> false).build(),
                CircuitBreakerConfig.custom().failureRateThreshold(50).slidingWindowSize(4).minimumNumberOfCalls(4)
                        .waitDurationInOpenState(Duration.ofMinutes(1))
                        .recordException(error -> error instanceof RateLimitedException).build());
        AtomicInteger calls = new AtomicInteger();

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> once.call(ProviderKey.ANGEL_ONE, () -> {
                calls.incrementAndGet();
                throw new RateLimitedException(ProviderKey.ANGEL_ONE, "slow down");
            })).isInstanceOf(RateLimitedException.class);
        }
        assertThatThrownBy(() -> once.call(ProviderKey.ANGEL_ONE, () -> {
            calls.incrementAndGet();
            return "should not run";
        })).isInstanceOf(ProviderUnavailableException.class);
        assertThat(calls).hasValue(4);
    }
}
