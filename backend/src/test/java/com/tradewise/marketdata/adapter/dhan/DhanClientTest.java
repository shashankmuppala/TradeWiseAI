package com.tradewise.marketdata.adapter.dhan;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.Divergence;
import com.tradewise.marketdata.MarketDataPortContract;
import com.tradewise.marketdata.ProviderInstrumentRef;
import com.tradewise.marketdata.RawCandle;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.tradewise.marketdata.adapter.upstox.UpstoxClient;
import com.tradewise.marketdata.adapter.upstox.UpstoxMarketDataAdapter;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class DhanClientTest {

    private final WireMockServer server = new WireMockServer(0);
    private DhanMarketDataAdapter adapter;

    @BeforeEach
    void start() {
        server.start();
        DhanClient client = new DhanClient(java.net.http.HttpClient.newHttpClient(), URI.create(server.baseUrl()),
                JsonMapper.builder().build());
        adapter = new DhanMarketDataAdapter(client);
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void dhanAndUpstoxBothMeetThePortContract() {
        CandleRequest request = sample();
        MarketDataPortContract.check(adapter, request);
        UpstoxMarketDataAdapter upstox = new UpstoxMarketDataAdapter(
                new UpstoxClient(java.net.http.HttpClient.newHttpClient(), URI.create("http://127.0.0.1:9"),
                        JsonMapper.builder().build()));
        MarketDataPortContract.check(upstox, request);
    }

    @Test
    void parsesHistoricalArraysAndFlagsAWideCloseGap() {
        server.stubFor(post(urlPathEqualTo("/v2/charts/historical")).willReturn(okJson("""
                {"open":[100],"high":[110],"low":[95],"close":[105],"volume":[1000],"timestamp":[1704177000]}""")));
        adapter.useToken("test-token");
        var candles = adapter.candles(sample());
        assertThat(candles).singleElement().satisfies(bar -> {
            assertThat(bar.close()).isEqualByComparingTo("105.0000");
            assertThat(bar.volume()).isEqualTo(1000);
            assertThat(bar.openTime()).isEqualTo(Instant.ofEpochSecond(1704177000));
        });
        RawCandle other = new RawCandle(candles.getFirst().openTime(), candles.getFirst().open(),
                candles.getFirst().high(), candles.getFirst().low(), new BigDecimal("105.20"), 1000, null);
        assertThat(Divergence.report(candles, List.of(other), new BigDecimal("1"))).startsWith("WITHIN");
        RawCandle far = new RawCandle(candles.getFirst().openTime(), candles.getFirst().open(),
                candles.getFirst().high(), candles.getFirst().low(), new BigDecimal("120"), 1000, null);
        assertThat(Divergence.report(candles, List.of(far), new BigDecimal("1"))).startsWith("DIVERGED");
    }

    private static CandleRequest sample() {
        return new CandleRequest(new ProviderInstrumentRef(Exchange.NSE, "1333"), Interval.ONE_DAY,
                Instant.parse("2024-01-01T00:00:00Z"), Instant.parse("2024-01-05T00:00:00Z"));
    }
}
