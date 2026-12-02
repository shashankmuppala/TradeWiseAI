package com.tradewise.security.crypto;

import java.util.Base64;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 32-byte AES key, supplied as base64 in {@code TRADEWISE_MASTER_KEY}. It stays out of the database and the
 * repository. When it is absent, secrets cannot be stored; the rest of the application still starts.
 */
@ConfigurationProperties("tradewise.crypto")
public record MasterKey(@DefaultValue("") String masterKey) {

    public boolean isConfigured() {
        return masterKey != null && !masterKey.isBlank();
    }

    public byte[] bytes() {
        if (!isConfigured()) {
            throw new IllegalStateException(
                    "Set TRADEWISE_MASTER_KEY (openssl rand -base64 32) before storing broker secrets");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(masterKey.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("TRADEWISE_MASTER_KEY is not valid base64", e);
        }
        if (decoded.length != 32) {
            throw new IllegalStateException("TRADEWISE_MASTER_KEY must decode to 32 bytes");
        }
        return decoded;
    }
}
