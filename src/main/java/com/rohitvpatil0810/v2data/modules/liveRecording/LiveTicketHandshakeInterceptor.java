package com.rohitvpatil0810.v2data.modules.liveRecording;

import com.rohitvpatil0810.v2data.common.security.JwtUtil;
import com.rohitvpatil0810.v2data.modules.auth.service.DBUserDetailsService;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * Authenticates live recording socket upgrades with the short-lived live
 * ticket (query parameter, since browsers cannot set Authorization headers
 * on WebSocket handshakes). The ticket itself is never logged.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LiveTicketHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtUtil jwtUtil;
    private final DBUserDetailsService dbUserDetailsService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String ticket = queryParam(request.getURI().getRawQuery(), "ticket");
        if (ticket == null || ticket.isBlank()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        try {
            var claims = jwtUtil.verifyLiveTicket(ticket);
            User user = (User) dbUserDetailsService.loadUserByUsername(claims.getSubject());
            if (!user.isEnabled()) {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                return false;
            }
            attributes.put("user", user);
            return true;
        } catch (Exception ex) {
            log.warn("Live ticket handshake rejected: {}", ex.getMessage());
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // No-op: connection state is tracked by the handler per session.
    }

    private static String queryParam(String rawQuery, String name) {
        if (rawQuery == null) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            String key = separator >= 0 ? pair.substring(0, separator) : pair;
            if (key.equals(name)) {
                String value = separator >= 0 ? pair.substring(separator + 1) : "";
                return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        return null;
    }
}
