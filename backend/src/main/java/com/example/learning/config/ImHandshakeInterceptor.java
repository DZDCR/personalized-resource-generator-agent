package com.example.learning.config;

import com.example.learning.auth.security.JwtClaims;
import com.example.learning.auth.service.ChatAccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * IM WebSocket 握手鉴权。
 *
 * <p>浏览器 WebSocket 无法自定义 Authorization 请求头，因此从握手 URL 的
 * {@code token} 参数读取访问令牌（也兼容 Authorization 头，便于非浏览器客户端）。
 * 验签后按 JWT 的 uid 找到 RBAC 账号，再解析其唯一绑定的聊天账号（students.id）。
 * 握手阶段不再接受客户端自行传入的 studentId。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtDecoder jwtDecoder;
    private final ChatAccountService chatAccountService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String token = tokenOf(request);
        if (token == null || token.isBlank()) {
            log.warn("im ws handshake rejected: missing token");
            return false;
        }
        try {
            Jwt jwt = jwtDecoder.decode(token);
            long authUserId = JwtClaims.userId(jwt);
            long studentId = chatAccountService.requireStudentId(authUserId);
            attributes.put("authUserId", authUserId);
            attributes.put("studentId", studentId);
            return true;
        } catch (Exception e) {
            log.warn("im ws handshake rejected: {}", e.getMessage());
            return false;
        }
    }

    private String tokenOf(ServerHttpRequest request) {
        String token = UriComponentsBuilder.fromUri(request.getURI()).build()
                .getQueryParams().getFirst("token");
        if (token != null && !token.isBlank()) {
            return token;
        }
        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return authorization.substring(7).trim();
        }
        return null;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 握手完成后无需额外处理。
    }
}
