package com.example.learning.config;

import com.example.learning.auth.security.ClientInfo;
import com.example.learning.auth.service.AuthAuditService;
import com.example.learning.common.BizException;
import com.example.learning.dto.im.MessageDto;
import com.example.learning.service.ImRealtimeService;
import com.example.learning.service.ImService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * IM WebSocket 处理器。
 * <p>协议：/ws/im?studentId=1
 * <pre>
 * 客户端 → 服务端：{"v":1,"type":"message.send","requestId":"r1","payload":{
 *   "conversationId":1,"clientMsgId":"uuid","content":"hello"}}
 * 服务端 → 客户端：{"type":"message.ack","requestId":"r1","payload":{...}}
 * </pre>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImWebSocketHandler extends TextWebSocketHandler {

    private final ImService imService;
    private final ImRealtimeService realtimeService;
    private final ImSessionRegistry sessionRegistry;
    private final ObjectMapper objectMapper;
    /** 聊天走 WebSocket，不经过 MVC 拦截器，操作日志在这里补记。 */
    private final AuthAuditService auditService;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long userId = userId(session);
        // 握手阶段只解析 studentId，不做鉴权：课程演示用，生产应校验登录态/Token。
        if (userId == null || !imService.studentExists(userId)) {
            closeQuietly(session, CloseStatus.POLICY_VIOLATION.withReason("invalid studentId"));
            return;
        }
        sessionRegistry.register(userId, session);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", userId);
        payload.put("serverTime", Instant.now().toEpochMilli());
        payload.put("heartbeatSeconds", 25);
        sessionRegistry.sendToSession(session, realtimeService.frame("connected", null, payload));
        log.info("im ws connected user={} session={}", userId, session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Long userId = userId(session);
        if (userId == null) {
            closeQuietly(session, CloseStatus.POLICY_VIOLATION);
            return;
        }

        String requestId = null;
        String type = "";
        try {
            JsonNode root = objectMapper.readTree(message.getPayload());
            requestId = root.path("requestId").asText(null);
            type = root.path("type").asText("");
            JsonNode payload = root.path("payload");

            switch (type) {
                // 心跳：客户端每 25s 发一次，服务端回 pong 维持连接并探测半开连接。
                case "ping" -> sendPong(session);
                // 发消息：落库后向会话成员广播 message.new，并给发送连接回 ACK。
                case "message.send" -> handleSend(session, userId, requestId, payload);
                // 已读回执：更新服务端游标，并同步给同账号的其他设备。
                case "message.read" -> handleRead(session, userId, requestId, payload);
                // 客户端重连后可主动请求一次在线确认。
                case "auth" -> sendConnected(session, userId);
                default -> sessionRegistry.sendToSession(session,
                        realtimeService.error(requestId, 400, "未知消息类型: " + type));
            }
        } catch (BizException e) {
            recordFailure(userId, type, session, e.getMessage());
            sessionRegistry.sendToSession(session, realtimeService.error(requestId, e.getCode(), e.getMessage()));
        } catch (Exception e) {
            log.warn("im ws handle failed user={} session={}", userId, session.getId(), e);
            recordFailure(userId, type, session, e.getClass().getSimpleName());
            sessionRegistry.sendToSession(session, realtimeService.error(requestId, 500, "消息处理失败"));
        }
    }

    /** 失败的聊天动作也要留痕，否则审计里只剩成功记录，看不出问题。 */
    private void recordFailure(Long userId, String type, WebSocketSession session, String reason) {
        if ("message.send".equals(type)) {
            record(userId, "IM_SEND", false, session, "发送聊天消息失败：" + reason);
        } else if ("message.read".equals(type)) {
            record(userId, "IM_READ", false, session, "标记会话已读失败：" + reason);
        }
    }

    /** 写一条操作审计。WebSocket 没有 HttpServletRequest，用握手头还原来源。 */
    private void record(Long userId, String eventType, boolean success, WebSocketSession session, String detail) {
        try {
            auditService.record(eventType, "student#" + userId, null, success, clientOf(session), detail);
        } catch (Exception e) {
            // 审计失败不能影响聊天本身
            log.warn("im ws audit failed event={} user={}", eventType, userId, e);
        }
    }

    private ClientInfo clientOf(WebSocketSession session) {
        var headers = session.getHandshakeHeaders();
        String ip = headers.getFirst("X-Forwarded-For");
        if (ip == null || ip.isBlank()) {
            ip = headers.getFirst("X-Real-IP");
        }
        if (ip == null || ip.isBlank()) {
            var address = session.getRemoteAddress();
            ip = address == null ? "unknown" : address.getAddress().getHostAddress();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.substring(0, ip.indexOf(',')).trim();
        }
        String ua = headers.getFirst("User-Agent");
        return new ClientInfo(ip == null || ip.isBlank() ? "unknown" : ip,
                ua == null || ua.isBlank() ? "unknown" : ua);
    }

    /**
     * 处理 message.send：校验参数后落库并广播，最后只给当前连接回 ACK。
     */
    private void handleSend(WebSocketSession session, Long userId, String requestId, JsonNode payload) {
        long conversationId = payload.path("conversationId").asLong(0);
        String clientMsgId = payload.path("clientMsgId").asText("");
        String content = payload.path("content").asText("");
        if (conversationId <= 0) {
            sessionRegistry.sendToSession(session, realtimeService.error(requestId, 400, "conversationId 无效"));
            return;
        }
        MessageDto dto = realtimeService.sendAndBroadcast(
                conversationId, userId, clientMsgId, content, session.getId());
        record(userId, "IM_SEND", true, session,
                String.format("发送聊天消息（会话 %d，WebSocket，%d 字）",
                        conversationId, content == null ? 0 : content.length()));
        sessionRegistry.sendToSession(session,
                realtimeService.frame("message.ack", requestId, dto));
    }

    /**
     * 处理 message.read：更新已读游标，仅同步给同账号的其他设备。
     */
    private void handleRead(WebSocketSession session, Long userId, String requestId, JsonNode payload) {
        long conversationId = payload.path("conversationId").asLong(0);
        long seq = payload.path("seq").asLong(0);
        if (conversationId <= 0) {
            sessionRegistry.sendToSession(session, realtimeService.error(requestId, 400, "conversationId 无效"));
            return;
        }
        long unread = imService.markRead(conversationId, userId, seq);
        realtimeService.broadcastRead(conversationId, userId, seq, unread, session.getId());
        record(userId, "IM_READ", true, session,
                String.format("标记会话已读（会话 %d，读至 %d，WebSocket）", conversationId, seq));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("conversationId", conversationId);
        result.put("seq", seq);
        result.put("unreadCount", unread);
        sessionRegistry.sendToSession(session,
                realtimeService.frame("message.read.ok", requestId, result));
    }

    private void sendPong(WebSocketSession session) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("serverTime", Instant.now().toEpochMilli());
        sessionRegistry.sendToSession(session, realtimeService.frame("pong", null, payload));
    }

    private void sendConnected(WebSocketSession session, Long userId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", userId);
        payload.put("serverTime", Instant.now().toEpochMilli());
        sessionRegistry.sendToSession(session, realtimeService.frame("connected", null, payload));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = userId(session);
        if (userId != null) {
            sessionRegistry.unregister(userId, session);
            log.info("im ws closed user={} session={} status={}", userId, session.getId(), status);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("im ws transport error session={}", session.getId(), exception);
    }

    private Long userId(WebSocketSession session) {
        Object value = session.getAttributes().get("studentId");
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (Exception e) {
            log.debug("close ws failed session={}", session.getId(), e);
        }
    }
}
