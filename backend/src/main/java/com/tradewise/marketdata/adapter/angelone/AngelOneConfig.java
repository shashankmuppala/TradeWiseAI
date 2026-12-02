package com.tradewise.marketdata.adapter.angelone;

import java.net.URI;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class AngelOneConfig {

    @Bean
    AngelOneClient angelOneClient(AngelOneProperties properties, JsonMapper jsonMapper) {
        return new AngelOneClient(AngelOneClient.httpClient(), properties.apiBase(), jsonMapper);
    }

    @Bean
    AngelOneMarketDataAdapter angelOneMarketDataAdapter(AngelOneClient client, AngelOneProperties properties) {
        return new AngelOneMarketDataAdapter(client, properties);
    }

    /** Visible for tests that point the client at a local server. */
    static AngelOneClient clientFor(URI apiBase, JsonMapper jsonMapper) {
        return new AngelOneClient(AngelOneClient.httpClient(), apiBase, jsonMapper);
    }
}
