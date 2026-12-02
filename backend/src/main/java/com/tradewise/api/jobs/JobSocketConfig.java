package com.tradewise.api.jobs;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
class JobSocketConfig implements WebSocketConfigurer {

    private final JobSocket socket;

    JobSocketConfig(JobSocket socket) {
        this.socket = socket;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socket, "/ws/jobs").setAllowedOrigins("http://127.0.0.1:5173", "http://localhost:5173");
    }
}
