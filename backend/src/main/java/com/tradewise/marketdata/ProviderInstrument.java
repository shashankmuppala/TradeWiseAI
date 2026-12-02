package com.tradewise.marketdata;

import com.tradewise.common.Exchange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * One row of a provider's instrument master, already normalised: {@code ticker} is the exchange symbol without
 * provider suffixes (RELIANCE, not RELIANCE-EQ) and {@code tickSize} is in rupees.
 *
 * @param isin null when the provider does not publish it
 */
public record ProviderInstrument(
        ProviderKey provider,
        ProviderInstrumentRef ref,
        String providerSymbol,
        Segment segment,
        String ticker,
        String name,
        String isin,
        int lotSize,
        BigDecimal tickSize,
        boolean closingAuctionEligible) {

    public ProviderInstrument {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(providerSymbol, "providerSymbol");
        Objects.requireNonNull(segment, "segment");
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(tickSize, "tickSize");
        if (lotSize < 1) {
            throw new IllegalArgumentException("lotSize must be >= 1");
        }
        if (tickSize.signum() < 0) {
            throw new IllegalArgumentException("tickSize must be >= 0");
        }
    }

    public Exchange exchange() {
        return ref.exchange();
    }
}
