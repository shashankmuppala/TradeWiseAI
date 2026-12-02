package com.tradewise.marketdata.adapter.dhan;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.MarketDataPort;
import com.tradewise.marketdata.ProviderCapabilities;
import com.tradewise.marketdata.ProviderInstrument;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.RateBand;
import com.tradewise.marketdata.RawCandle;
import com.tradewise.marketdata.SessionExpiredException;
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

/** Skeleton. Historical parsing is covered by contract tests; there is no live login. */
public final class DhanMarketDataAdapter implements MarketDataPort {

    /** Stay under the published Data API order of about 10 requests a second. */
    public static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(
            Set.of(Exchange.NSE, Exchange.BSE),
            Map.of(Interval.ONE_DAY, Duration.ofDays(3650), Interval.ONE_HOUR, Duration.ofDays(365)),
            List.of(RateBand.perSecond(5), RateBand.perMinute(100)));

    private final DhanClient client;
    private volatile String accessToken;

    public DhanMarketDataAdapter(DhanClient client) {
        this.client = client;
    }

    void useToken(String accessToken) {
        this.accessToken = accessToken;
    }

    @Override
    public ProviderKey providerKey() {
        return ProviderKey.DHAN;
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
        if (token == null || token.isBlank()) {
            throw new SessionExpiredException(ProviderKey.DHAN, "Dhan has no access token");
        }
        return client.candles(token, request);
    }
}

@ConfigurationProperties("tradewise.marketdata.dhan")
record DhanProperties(@DefaultValue("https://api.dhan.co") URI apiBase) {
}

@Configuration(proxyBeanMethods = false)
class DhanConfig {

    @Bean
    DhanClient dhanClient(DhanProperties properties, JsonMapper jsonMapper) {
        return new DhanClient(java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                properties.apiBase(), jsonMapper);
    }

    @Bean
    DhanMarketDataAdapter dhanMarketDataAdapter(DhanClient client) {
        return new DhanMarketDataAdapter(client);
    }
}
