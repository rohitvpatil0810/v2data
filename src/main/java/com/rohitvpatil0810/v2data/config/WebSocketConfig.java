package com.rohitvpatil0810.v2data.config;

import com.rohitvpatil0810.v2data.modules.liveRecording.LiveRecordingWebSocketHandler;
import com.rohitvpatil0810.v2data.modules.liveRecording.LiveTicketHandshakeInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Arrays;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final LiveRecordingWebSocketHandler liveRecordingWebSocketHandler;
    private final LiveTicketHandshakeInterceptor liveTicketHandshakeInterceptor;

    @Value("${CORS_ALLOWED_ORIGIN_PATTERNS:http://localhost:3000,http://127.0.0.1:3000,https://*.vercel.app}")
    private String allowedOriginPatterns;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(liveRecordingWebSocketHandler, "/ws/live")
                .addInterceptors(liveTicketHandshakeInterceptor)
                .setAllowedOriginPatterns(Arrays.stream(allowedOriginPatterns.split(","))
                        .map(String::trim)
                        .filter(origin -> !origin.isEmpty())
                        .toArray(String[]::new));
    }
}
