package com.tradewise.common;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Exchange trading symbol, for example {@code NSE:RELIANCE}. */
public record Symbol(Exchange exchange, String ticker) {

    private static final Pattern TICKER = Pattern.compile("[A-Z0-9&\\-_. ]{1,32}");

    public Symbol {
        Objects.requireNonNull(exchange, "exchange");
        Objects.requireNonNull(ticker, "ticker");
        ticker = ticker.strip().toUpperCase(Locale.ROOT);
        if (!TICKER.matcher(ticker).matches()) {
            throw new IllegalArgumentException("Invalid ticker: " + ticker);
        }
    }

    public static Symbol nse(String ticker) {
        return new Symbol(Exchange.NSE, ticker);
    }

    @Override
    public String toString() {
        return exchange + ":" + ticker;
    }
}
