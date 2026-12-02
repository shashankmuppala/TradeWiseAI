package com.tradewise.platform;

import com.tradewise.common.ClockPort;
import java.time.Clock;
import java.time.Instant;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ClockConfig {

    @Bean
    ClockPort clockPort() {
        Clock system = Clock.systemUTC();
        return () -> Instant.now(system);
    }
}
