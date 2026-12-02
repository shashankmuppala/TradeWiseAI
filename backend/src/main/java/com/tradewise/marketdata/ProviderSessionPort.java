package com.tradewise.marketdata;

/**
 * Lifecycle of a provider session. Login itself is provider-specific (Angel One uses PIN and TOTP, Upstox uses an
 * OAuth redirect), so each adapter exposes its own login method; this port covers what ingestion needs.
 */
public interface ProviderSessionPort {

    ProviderKey providerKey();

    SessionStatus status();

    /** Ends the session at the provider (best effort) and forgets local tokens. */
    void logout();
}
