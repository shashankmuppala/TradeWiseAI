package com.tradewise.marketdata.adapter.angelone;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param allowLogin stays false until the user confirms the network does not intercept broker traffic
 * @param autoLogin uses the stored TOTP secret; it has no effect while {@code allowLogin} is false
 */
@ConfigurationProperties("tradewise.marketdata.angelone")
public record AngelOneProperties(
        @DefaultValue("https://apiconnect.angelone.in") URI apiBase,
        @DefaultValue("https://margincalculator.angelone.in/OpenAPI_File/files/OpenAPIScripMaster.json")
        URI instrumentsUrl,
        @DefaultValue("false") boolean allowLogin,
        @DefaultValue("false") boolean autoLogin,
        @DefaultValue("") String apiKey,
        @DefaultValue("") String clientCode,
        @DefaultValue("") String pin) {

    @Override
    public String toString() {
        return "AngelOneProperties[allowLogin=" + allowLogin + ", autoLogin=" + autoLogin
                + ", credentials=" + (apiKey.isBlank() ? "absent" : "present") + "]";
    }
}
