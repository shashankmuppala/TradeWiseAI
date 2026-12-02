package com.tradewise.marketdata.adapter.angelone;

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
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public final class AngelOneMarketDataAdapter implements MarketDataPort {

    /** Published limits are 2/s, 40/min and 2,000/h. These sit strictly below all three. */
    public static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(
            Set.of(Exchange.NSE, Exchange.BSE),
            Map.of(
                    Interval.ONE_MINUTE, Duration.ofDays(30),
                    Interval.FIVE_MINUTES, Duration.ofDays(100),
                    Interval.FIFTEEN_MINUTES, Duration.ofDays(200),
                    Interval.THIRTY_MINUTES, Duration.ofDays(200),
                    Interval.ONE_HOUR, Duration.ofDays(400),
                    Interval.ONE_DAY, Duration.ofDays(2000)),
            List.of(RateBand.perSecond(1), RateBand.perMinute(35), RateBand.perHour(1800)));

    private final AngelOneClient client;
    private final AngelOneProperties properties;
    private volatile String jwt;

    public AngelOneMarketDataAdapter(AngelOneClient client, AngelOneProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    void useToken(String jwt) {
        this.jwt = jwt;
    }

    @Override
    public ProviderKey providerKey() {
        return ProviderKey.ANGEL_ONE;
    }

    @Override
    public ProviderCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public Stream<ProviderInstrument> instruments() {
        return client.instruments(properties.apiKey(), properties.instrumentsUrl()).stream();
    }

    @Override
    public List<RawCandle> candles(CandleRequest request) {
        String token = jwt;
        if (token == null) {
            throw new SessionExpiredException(ProviderKey.ANGEL_ONE, "Log in to Angel One before requesting candles");
        }
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new SessionExpiredException(ProviderKey.ANGEL_ONE, "Angel One API key is not configured");
        }
        return client.candles(properties.apiKey(), token, request);
    }
}
