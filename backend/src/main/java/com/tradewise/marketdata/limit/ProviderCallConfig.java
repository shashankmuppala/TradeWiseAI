package com.tradewise.marketdata.limit;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ProviderCallConfig {

    @Bean
    ProviderCallGuard providerCallGuard() {
        return ProviderCallGuard.production();
    }
}
