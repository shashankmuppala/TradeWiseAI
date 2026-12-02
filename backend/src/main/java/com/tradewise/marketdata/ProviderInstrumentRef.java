package com.tradewise.marketdata;

import com.tradewise.common.Exchange;
import java.util.Objects;

/** A provider's own identifier for an instrument, e.g. Angel One token {@code 2885} on NSE for RELIANCE. */
public record ProviderInstrumentRef(Exchange exchange, String token) {

    public ProviderInstrumentRef {
        Objects.requireNonNull(exchange, "exchange");
        Objects.requireNonNull(token, "token");
        if (!token.matches("[A-Za-z0-9|_\\-]{1,64}")) {
            throw new IllegalArgumentException("Invalid provider token: " + token);
        }
    }

    @Override
    public String toString() {
        return exchange + ":" + token;
    }
}
