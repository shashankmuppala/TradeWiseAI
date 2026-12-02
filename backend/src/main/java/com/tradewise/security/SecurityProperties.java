package com.tradewise.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("tradewise.security")
public record SecurityProperties(@DefaultValue Login login, @DefaultValue Bootstrap bootstrap,
        @DefaultValue("") String metricsToken) {

    public record Login(@DefaultValue("5") int maxFailures, @DefaultValue("15m") Duration window) {
    }

    public record Bootstrap(String username, String password) {

        boolean isConfigured() {
            return username != null && !username.isBlank() && password != null && !password.isBlank();
        }
    }
}
