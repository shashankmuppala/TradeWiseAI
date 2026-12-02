package com.tradewise.marketdata.adapter.dhan;

import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.ProviderResponseException;
import com.tradewise.marketdata.ProviderUnavailableException;
import com.tradewise.marketdata.RateLimitedException;
import com.tradewise.marketdata.RawCandle;
import com.tradewise.marketdata.SessionExpiredException;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read-only historical candles for the published Dhan charts shape. Login and the instrument master are not
 * implemented, and this client is not called unless a test or a future job supplies a token.
 */
public final class DhanClient {

    private final HttpClient http;
    private final URI apiBase;
    private final JsonMapper json;

    public DhanClient(HttpClient http, URI apiBase, JsonMapper json) {
        this.http = http;
        this.apiBase = apiBase;
        this.json = json;
    }

    public List<RawCandle> candles(String accessToken, CandleRequest request) {
        String body = """
                {"securityId":"%s","exchangeSegment":"NSE_EQ","instrument":"EQUITY","expiryCode":0,"oi":false,\
                "fromDate":"%s","toDate":"%s"}""".formatted(
                request.instrument().token(),
                LocalDate.ofInstant(request.from(), ZoneOffset.UTC),
                LocalDate.ofInstant(request.to(), ZoneOffset.UTC));
        HttpRequest httpRequest = HttpRequest.newBuilder(apiBase.resolve("/v2/charts/historical"))
                .header("access-token", accessToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new ProviderUnavailableException(ProviderKey.DHAN, "Dhan is unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException(ProviderKey.DHAN, "Call to Dhan was interrupted", e);
        }
        if (response.statusCode() == 401) {
            throw new SessionExpiredException(ProviderKey.DHAN, "Dhan session is not valid");
        }
        if (response.statusCode() == 429) {
            throw new RateLimitedException(ProviderKey.DHAN, "Dhan rate limit reached");
        }
        if (response.statusCode() >= 500) {
            throw new ProviderUnavailableException(ProviderKey.DHAN, "Dhan returned " + response.statusCode(), null);
        }
        return parse(json.readTree(response.body()));
    }

    private static List<RawCandle> parse(JsonNode root) {
        JsonNode open = root.path("open");
        JsonNode high = root.path("high");
        JsonNode low = root.path("low");
        JsonNode close = root.path("close");
        JsonNode volume = root.path("volume");
        JsonNode timestamp = root.path("timestamp");
        if (!close.isArray() || close.size() != open.size() || close.size() != timestamp.size()) {
            throw new ProviderResponseException(ProviderKey.DHAN, "", "Dhan candle arrays do not line up", null);
        }
        List<RawCandle> candles = new ArrayList<>();
        for (int i = 0; i < close.size(); i++) {
            candles.add(new RawCandle(Instant.ofEpochSecond(timestamp.get(i).asLong()),
                    money(open.get(i)), money(high.get(i)), money(low.get(i)), money(close.get(i)),
                    volume.get(i).asLong(), null));
        }
        return candles;
    }

    private static BigDecimal money(JsonNode node) {
        return new BigDecimal(node.asString()).setScale(4, RoundingMode.HALF_UP);
    }
}
