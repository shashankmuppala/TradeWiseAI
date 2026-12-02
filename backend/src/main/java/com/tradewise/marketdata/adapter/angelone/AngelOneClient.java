package com.tradewise.marketdata.adapter.angelone;

import com.tradewise.common.ClockPort;
import com.tradewise.common.Exchange;
import com.tradewise.common.Interval;
import com.tradewise.marketdata.CandleRequest;
import com.tradewise.marketdata.MarketDataException;
import com.tradewise.marketdata.ProviderInstrument;
import com.tradewise.marketdata.ProviderInstrumentRef;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.ProviderResponseException;
import com.tradewise.marketdata.ProviderUnavailableException;
import com.tradewise.marketdata.RateLimitedException;
import com.tradewise.marketdata.RawCandle;
import com.tradewise.marketdata.Segment;
import com.tradewise.marketdata.SessionExpiredException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only class that speaks Angel One's HTTP API, and only the read endpoints: login, instrument master, and
 * candles. Order, GTT, holdings, and position endpoints are not referenced.
 */
public final class AngelOneClient {

    static final Set<String> SESSION_ERROR_CODES = Set.of("AG8001", "AG8002", "AG8003", "AB1010", "AB1011");

    private static final DateTimeFormatter ANGEL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ClockPort.MARKET_ZONE);

    private final HttpClient http;
    private final URI apiBase;
    private final JsonMapper json;
    private final String clientLocalIp;
    private final String macAddress;

    public AngelOneClient(HttpClient http, URI apiBase, JsonMapper json) {
        this(http, apiBase, json, "127.0.0.1", "00-00-00-00-00-00");
    }

    AngelOneClient(HttpClient http, URI apiBase, JsonMapper json, String clientLocalIp, String macAddress) {
        this.http = http;
        this.apiBase = apiBase;
        this.json = json;
        this.clientLocalIp = clientLocalIp;
        this.macAddress = macAddress;
    }

    public static HttpClient httpClient() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public record LoginResult(String jwtToken, String refreshToken, String feedToken) {

        @Override
        public String toString() {
            return "LoginResult[redacted]";
        }
    }

    public LoginResult login(String apiKey, String clientCode, String pin, String totp) {
        String body = json.writeValueAsString(java.util.Map.of(
                "clientcode", clientCode, "password", pin, "totp", totp));
        JsonNode data = post(apiBase.resolve("/rest/auth/angelbroking/user/v1/loginByPassword"), apiKey, null, body)
                .path("data");
        String jwt = text(data, "jwtToken");
        if (jwt == null || jwt.isBlank()) {
            throw new ProviderResponseException(ProviderKey.ANGEL_ONE, "", "Login response has no jwtToken", null);
        }
        return new LoginResult(jwt, text(data, "refreshToken"), text(data, "feedToken"));
    }

    public List<RawCandle> candles(String apiKey, String jwt, CandleRequest request) {
        String body = json.writeValueAsString(java.util.Map.of(
                "exchange", request.instrument().exchange().name(),
                "symboltoken", request.instrument().token(),
                "interval", angelInterval(request.interval()),
                "fromdate", ANGEL_TIME.format(request.from()),
                "todate", ANGEL_TIME.format(request.to().minusSeconds(60))));
        JsonNode root = post(apiBase.resolve("/rest/secure/angelbroking/historical/v1/getCandleData"),
                apiKey, jwt, body);
        JsonNode data = root.get("data");
        if (data == null || data.isNull() || !data.isArray()) {
            return List.of();
        }
        List<RawCandle> candles = new ArrayList<>();
        for (JsonNode row : data) {
            Instant openTime = OffsetDateTime.parse(row.get(0).asString()).toInstant();
            if (openTime.isBefore(request.from()) || !openTime.isBefore(request.to())) {
                continue;
            }
            candles.add(new RawCandle(openTime, decimal(row.get(1)), decimal(row.get(2)), decimal(row.get(3)),
                    decimal(row.get(4)), row.get(5).asLong(), null));
        }
        return candles;
    }

    /** Cash equities ({@code *-EQ}) and indices ({@code AMXIDX}) on NSE and BSE. Everything else is skipped. */
    public List<ProviderInstrument> instruments(String apiKey, URI instrumentMaster) {
        byte[] body = getBytes(instrumentMaster, apiKey);
        if (body.length >= 2 && (body[0] & 0xff) == 0x1f && (body[1] & 0xff) == 0x8b) {
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                body = in.readAllBytes();
            } catch (IOException e) {
                throw new ProviderResponseException(ProviderKey.ANGEL_ONE, "",
                        "Instrument master is not valid gzip", e);
            }
        }
        JsonNode rows = json.readTree(body);
        if (!rows.isArray()) {
            throw new ProviderResponseException(ProviderKey.ANGEL_ONE, "",
                    "Instrument master is not a JSON array", null);
        }
        List<ProviderInstrument> instruments = new ArrayList<>();
        for (JsonNode row : rows) {
            ProviderInstrument instrument = toInstrument(row);
            if (instrument != null) {
                instruments.add(instrument);
            }
        }
        return instruments;
    }

    private ProviderInstrument toInstrument(JsonNode row) {
        Exchange exchange = exchange(text(row, "exch_seg"));
        if (exchange == null) {
            return null;
        }
        String symbol = text(row, "symbol");
        String instrumentType = text(row, "instrumenttype");
        Segment segment;
        String ticker;
        if (symbol != null && symbol.endsWith("-EQ") && (instrumentType == null || instrumentType.isBlank())) {
            segment = Segment.EQ;
            ticker = symbol.substring(0, symbol.length() - 3).toUpperCase(Locale.ROOT);
        } else if ("AMXIDX".equalsIgnoreCase(instrumentType)) {
            segment = Segment.INDEX;
            ticker = symbol.toUpperCase(Locale.ROOT);
        } else {
            return null;
        }
        BigDecimal tick = decimal(row.get("tick_size"));
        if (tick.compareTo(BigDecimal.ONE) >= 0) {
            tick = tick.movePointLeft(2);
        }
        int lot = row.path("lotsize").asInt(1);
        return new ProviderInstrument(ProviderKey.ANGEL_ONE, new ProviderInstrumentRef(exchange, text(row, "token")),
                symbol, segment, ticker, text(row, "name"), null, Math.max(lot, 1), tick,
                row.path("is_cas_enabled").asBoolean(false));
    }

    private JsonNode post(URI uri, String apiKey, String jwt, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-UserType", "USER")
                .header("X-SourceID", "WEB")
                .header("X-ClientLocalIP", clientLocalIp)
                .header("X-ClientPublicIP", clientLocalIp)
                .header("X-MACAddress", macAddress)
                .header("X-PrivateKey", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (jwt != null) {
            request.header("Authorization", "Bearer " + jwt);
        }
        return parse(send(request.build()));
    }

    private byte[] getBytes(URI uri, String apiKey) {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json")
                .header("X-PrivateKey", apiKey == null ? "" : apiKey)
                .GET()
                .build();
        HttpResponse<byte[]> response = sendBytes(request);
        if (response.statusCode() >= 500) {
            throw new ProviderUnavailableException(ProviderKey.ANGEL_ONE,
                    "Angel One returned HTTP " + response.statusCode(), null);
        }
        if (response.statusCode() != 200) {
            throw new ProviderResponseException(ProviderKey.ANGEL_ONE, "",
                    "Instrument master returned HTTP " + response.statusCode(), null);
        }
        return response.body();
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ProviderUnavailableException(ProviderKey.ANGEL_ONE, "Angel One is unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException(ProviderKey.ANGEL_ONE, "Call to Angel One was interrupted", e);
        }
    }

    private HttpResponse<byte[]> sendBytes(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new ProviderUnavailableException(ProviderKey.ANGEL_ONE, "Angel One is unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException(ProviderKey.ANGEL_ONE, "Call to Angel One was interrupted", e);
        }
    }

    private JsonNode parse(HttpResponse<String> response) {
        String body = response.body() == null ? "" : response.body();
        if (response.statusCode() == 429 || isRateLimitBody(response.statusCode(), body)) {
            throw new RateLimitedException(ProviderKey.ANGEL_ONE, "Angel One rate limit reached");
        }
        if (response.statusCode() >= 500) {
            throw new ProviderUnavailableException(ProviderKey.ANGEL_ONE,
                    "Angel One returned HTTP " + response.statusCode(), null);
        }
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (RuntimeException e) {
            throw new ProviderResponseException(ProviderKey.ANGEL_ONE, "",
                    "Angel One returned HTTP " + response.statusCode() + " with an unreadable body", e);
        }
        String errorCode = root.path("errorcode").asString("");
        if (SESSION_ERROR_CODES.contains(errorCode) || response.statusCode() == 401) {
            throw new SessionExpiredException(ProviderKey.ANGEL_ONE, "Angel One session is not valid");
        }
        if (!statusOk(root)) {
            throw new ProviderResponseException(ProviderKey.ANGEL_ONE, errorCode,
                    "Angel One rejected the request (" + errorCode + ")", null);
        }
        return root;
    }

    private static boolean isRateLimitBody(int status, String body) {
        return status == 403 && body.toLowerCase(Locale.ROOT).contains("access denied");
    }

    private static boolean statusOk(JsonNode root) {
        JsonNode status = root.get("status");
        if (status == null || status.isNull()) {
            return false;
        }
        return status.isBoolean() ? status.asBoolean() : "true".equalsIgnoreCase(status.asString());
    }

    static String angelInterval(Interval interval) {
        return switch (interval) {
            case ONE_MINUTE -> "ONE_MINUTE";
            case FIVE_MINUTES -> "FIVE_MINUTE";
            case FIFTEEN_MINUTES -> "FIFTEEN_MINUTE";
            case THIRTY_MINUTES -> "THIRTY_MINUTE";
            case ONE_HOUR -> "ONE_HOUR";
            case ONE_DAY -> "ONE_DAY";
        };
    }

    private static Exchange exchange(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "nse", "nse_cm" -> Exchange.NSE;
            case "bse", "bse_cm" -> Exchange.BSE;
            default -> null;
        };
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static BigDecimal decimal(JsonNode node) {
        if (node == null || node.isNull()) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(node.asString()).setScale(4, RoundingMode.HALF_UP);
    }

    /** Keeps the exception hierarchy visible to callers without a second wrapping. */
    static MarketDataException unwrap(Throwable error) {
        return error instanceof MarketDataException market ? market : new ProviderUnavailableException(
                ProviderKey.ANGEL_ONE, error.getMessage(), error);
    }
}
