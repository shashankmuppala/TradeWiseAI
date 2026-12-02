package com.tradewise.marketdata.adapter.upstox;

import com.tradewise.common.ClockPort;
import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.ProviderInstrumentRef;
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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read-only historical candles. Instrument master and OAuth login are intentionally not implemented yet;
 * Angel One is the primary source.
 */
public final class UpstoxClient {

    private final HttpClient http;
    private final URI apiBase;
    private final JsonMapper json;

    public UpstoxClient(HttpClient http, URI apiBase, JsonMapper json) {
        this.http = http;
        this.apiBase = apiBase;
        this.json = json;
    }

    public List<RawCandle> candles(String accessToken, CandleRequest request) {
        LocalDate from = LocalDate.ofInstant(request.from(), ClockPort.MARKET_ZONE);
        LocalDate to = LocalDate.ofInstant(request.to().minusSeconds(1), ClockPort.MARKET_ZONE);
        String key = URLEncoder.encode(request.instrument().token(), StandardCharsets.UTF_8);
        URI uri = apiBase.resolve("/v2/historical-candle/" + key + "/" + upstoxInterval(request.interval())
                + "/" + to + "/" + from);
        HttpRequest httpRequest = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> response = send(httpRequest);
        if (response.statusCode() == 401) {
            throw new SessionExpiredException(ProviderKey.UPSTOX, "Upstox session is not valid");
        }
        if (response.statusCode() == 429) {
            throw new RateLimitedException(ProviderKey.UPSTOX, "Upstox rate limit reached");
        }
        if (response.statusCode() >= 500) {
            throw new ProviderUnavailableException(ProviderKey.UPSTOX,
                    "Upstox returned HTTP " + response.statusCode(), null);
        }
        JsonNode root = json.readTree(response.body());
        if (!"success".equalsIgnoreCase(root.path("status").asString())) {
            throw new ProviderResponseException(ProviderKey.UPSTOX, root.path("status").asString(""),
                    "Upstox rejected the candle request", null);
        }
        List<RawCandle> candles = new ArrayList<>();
        for (JsonNode row : root.path("data").path("candles")) {
            candles.add(new RawCandle(OffsetDateTime.parse(row.get(0).asString()).toInstant(),
                    decimal(row.get(1)), decimal(row.get(2)), decimal(row.get(3)), decimal(row.get(4)),
                    row.get(5).asLong(), row.size() > 6 && !row.get(6).isNull() ? row.get(6).asLong() : null));
        }
        return candles;
    }

    static String upstoxInterval(Interval interval) {
        return switch (interval) {
            case ONE_MINUTE -> "1minute";
            case FIVE_MINUTES -> "5minute";
            case FIFTEEN_MINUTES -> "15minute";
            case THIRTY_MINUTES -> "30minute";
            case ONE_HOUR -> "1hour";
            case ONE_DAY -> "day";
        };
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ProviderUnavailableException(ProviderKey.UPSTOX, "Upstox is unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException(ProviderKey.UPSTOX, "Call to Upstox was interrupted", e);
        }
    }

    private static BigDecimal decimal(JsonNode node) {
        return new BigDecimal(node.asString()).setScale(4, RoundingMode.HALF_UP);
    }

    static ProviderInstrumentRef ref(Exchange exchange, String instrumentKey) {
        return new ProviderInstrumentRef(exchange, instrumentKey);
    }
}
