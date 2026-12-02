package com.tradewise.marketdata.adapter.upstox;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.ProviderInstrumentRef;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class UpstoxClientTest {

    private final WireMockServer server = new WireMockServer(0);
    private UpstoxClient client;

    @BeforeEach
    void start() {
        server.start();
        client = new UpstoxClient(UpstoxClientHttp.client(), URI.create(server.baseUrl()), JsonMapper.builder().build());
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void readsADailyCandle() {
        server.stubFor(get(urlPathMatching("/v2/historical-candle/.*"))
                .willReturn(okJson("""
                        {"status":"success","data":{"candles":[
                        ["2024-01-02T00:00:00+05:30",2500,2550,2480,2525,90000,0]]}}""")));

        var candles = client.candles("token", new CandleRequest(
                new ProviderInstrumentRef(Exchange.NSE, "NSE_EQ|INE002A01018"), Interval.ONE_DAY,
                Instant.parse("2024-01-01T18:30:00Z"), Instant.parse("2024-01-03T18:30:00Z")));

        assertThat(candles).singleElement().satisfies(bar -> {
            assertThat(bar.close()).isEqualByComparingTo("2525.0000");
            assertThat(bar.volume()).isEqualTo(90000);
        });
    }
}
