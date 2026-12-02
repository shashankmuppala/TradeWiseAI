package com.tradewise.marketdata.adapter.upstox;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.MarketDataPort;
import com.tradewise.marketdata.ProviderCapabilities;
import com.tradewise.marketdata.ProviderInstrument;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.ProviderSessionPort;
import com.tradewise.marketdata.RateBand;
import com.tradewise.marketdata.RawCandle;
import com.tradewise.marketdata.SessionExpiredException;
import com.tradewise.marketdata.SessionStatus;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Skeleton: candle parsing works; login and the instrument master are deferred. */
public final class UpstoxMarketDataAdapter implements MarketDataPort, ProviderSessionPort {

    /** Published standard-plan limits are 50/s, 500/min and 2,000 per 30 min. Stay below them. */
    public static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(
            Set.of(Exchange.NSE, Exchange.BSE),
            Map.of(
                    Interval.ONE_MINUTE, Duration.ofDays(30),
                    Interval.FIVE_MINUTES, Duration.ofDays(90),
                    Interval.FIFTEEN_MINUTES, Duration.ofDays(180),
                    Interval.THIRTY_MINUTES, Duration.ofDays(180),
                    Interval.ONE_HOUR, Duration.ofDays(365),
                    Interval.ONE_DAY, Duration.ofDays(3650)),
            List.of(RateBand.perSecond(25), RateBand.perMinute(400)));

    private final UpstoxClient client;
    private volatile String accessToken;

    public UpstoxMarketDataAdapter(UpstoxClient client) {
        this.client = client;
    }

    void useToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public ProviderKey providerKey() {
        return ProviderKey.UPSTOX;
    }

    @Override
    public ProviderCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public Stream<ProviderInstrument> instruments() {
        return Stream.empty();
    }

    @Override
    public List<RawCandle> candles(CandleRequest request) {
        String token = accessToken;
        if (token == null) {
            throw new SessionExpiredException(ProviderKey.UPSTOX, "Upstox has no access token");
        }
        return client.candles(token, request);
    }

    @Override
    public SessionStatus status() {
        return SessionStatus.none();
    }

    @Override
    public void logout() {
        accessToken = null;
    }
}

@ConfigurationProperties("tradewise.marketdata.upstox")
record UpstoxProperties(@DefaultValue("https://api.upstox.com") URI apiBase) {
}

@Configuration(proxyBeanMethods = false)
class UpstoxConfig {

    @Bean
    UpstoxClient upstoxClient(UpstoxProperties properties, JsonMapper jsonMapper) {
        return new UpstoxClient(UpstoxClientHttp.client(), properties.apiBase(), jsonMapper);
    }

    @Bean
    UpstoxMarketDataAdapter upstoxMarketDataAdapter(UpstoxClient client) {
        return new UpstoxMarketDataAdapter(client);
    }
}

final class UpstoxClientHttp {
    private UpstoxClientHttp() {
    }

    static java.net.http.HttpClient client() {
        return java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }
}
