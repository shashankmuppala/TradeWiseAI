package com.tradewise.marketdata.adapter.angelone;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.ProviderInstrumentRef;
import com.tradewise.marketdata.RateLimitedException;
import com.tradewise.marketdata.Segment;
import com.tradewise.marketdata.SessionExpiredException;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AngelOneClientTest {

    private final WireMockServer server = new WireMockServer(0);
    private AngelOneClient client;

    @BeforeEach
    void start() {
        server.start();
        client = new AngelOneClient(AngelOneClient.httpClient(), URI.create(server.baseUrl()),
                JsonMapper.builder().build());
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void logsInAndReadsDailyCandles() {
        server.stubFor(post(urlPathEqualTo("/rest/auth/angelbroking/user/v1/loginByPassword"))
                .willReturn(okJson("""
                        {"status":true,"message":"SUCCESS","errorcode":"","data":
                        {"jwtToken":"jwt-value","refreshToken":"refresh-value","feedToken":"feed-value"}}""")));
        server.stubFor(post(urlPathEqualTo("/rest/secure/angelbroking/historical/v1/getCandleData"))
                .willReturn(okJson("""
                        {"status":true,"message":"SUCCESS","errorcode":"","data":[
                        ["2024-01-02T00:00:00+05:30",100.5,110,99,105,12345]]}""")));

        assertThat(client.login("api-key", "A123", "pin", "123456").jwtToken()).isEqualTo("jwt-value");
        var candles = client.candles("api-key", "jwt-value", new CandleRequest(
                new ProviderInstrumentRef(Exchange.NSE, "2885"), Interval.ONE_DAY,
                Instant.parse("2024-01-01T18:30:00Z"), Instant.parse("2024-01-02T18:30:00Z")));

        assertThat(candles).singleElement().satisfies(bar -> {
            assertThat(bar.open()).isEqualByComparingTo("100.5000");
            assertThat(bar.close()).isEqualByComparingTo("105.0000");
            assertThat(bar.volume()).isEqualTo(12345);
        });
    }

    @Test
    void aForbiddenRateLimitIsNotTreatedAsASessionExpiry() {
        server.stubFor(post(urlPathEqualTo("/rest/secure/angelbroking/historical/v1/getCandleData"))
                .willReturn(aResponse().withStatus(403).withBody("Access denied because of exceeding rate limit")));

        assertThatThrownBy(() -> client.candles("api-key", "jwt", request()))
                .isInstanceOf(RateLimitedException.class);
    }

    @Test
    void anExpiredTokenIsReportedByErrorCode() {
        server.stubFor(post(urlPathEqualTo("/rest/secure/angelbroking/historical/v1/getCandleData"))
                .willReturn(okJson("{\"status\":false,\"message\":\"Token Expired\",\"errorcode\":\"AG8002\"}")));

        assertThatThrownBy(() -> client.candles("api-key", "jwt", request()))
                .isInstanceOf(SessionExpiredException.class);
    }

    @Test
    void instrumentMasterKeepsEquitiesAndIndicesOnly() {
        server.stubFor(get(urlPathEqualTo("/master.json")).willReturn(okJson("""
                [{"token":"2885","symbol":"RELIANCE-EQ","name":"RELIANCE","lotsize":"1","instrumenttype":"",
                  "exch_seg":"nse_cm","tick_size":"5.000000","is_cas_enabled":true},
                 {"token":"99926000","symbol":"Nifty 50","name":"NIFTY","lotsize":"1","instrumenttype":"AMXIDX",
                  "exch_seg":"NSE","tick_size":"0","is_cas_enabled":true},
                 {"token":"1","symbol":"RELIANCE24DECFUT","name":"RELIANCE","lotsize":"250","instrumenttype":"FUTSTK",
                  "exch_seg":"NFO","tick_size":"5","is_cas_enabled":false}]""")));

        var instruments = client.instruments("api-key", URI.create(server.baseUrl() + "/master.json"));

        assertThat(instruments).hasSize(2);
        assertThat(instruments.getFirst().ticker()).isEqualTo("RELIANCE");
        assertThat(instruments.getFirst().segment()).isEqualTo(Segment.EQ);
        assertThat(instruments.getFirst().tickSize()).isEqualByComparingTo("0.0500");
        assertThat(instruments.getFirst().closingAuctionEligible()).isTrue();
        assertThat(instruments.get(1).ticker()).isEqualTo("NIFTY 50");
        assertThat(instruments.get(1).segment()).isEqualTo(Segment.INDEX);
    }

    private static CandleRequest request() {
        return new CandleRequest(new ProviderInstrumentRef(Exchange.NSE, "2885"), Interval.ONE_DAY,
                Instant.parse("2024-01-01T18:30:00Z"), Instant.parse("2024-01-02T18:30:00Z"));
    }
}
