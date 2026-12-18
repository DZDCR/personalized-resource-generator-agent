package com.example.learning.controller;

import com.example.learning.auth.security.AuthCodes;
import com.example.learning.auth.security.JwtClaims;
import com.example.learning.auth.service.ChatAccountService;
import com.example.learning.common.ApiResult;
import com.example.learning.logging.aop.OperationLog;
import com.example.learning.common.BizException;
import com.example.learning.dto.im.*;
import com.example.learning.service.ImRealtimeService;
import com.example.learning.service.ImService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 实时聊天 REST 接口。
 * <p>WebSocket 负责实时收发；这些接口负责首屏加载、历史消息、离线补拉和创建会话。
 * <p>聊天身份来自登录账号绑定的 students.id（见 ChatAccountService）。
 * 请求里的 studentId 仅为兼容旧客户端，必须与登录账号一致，不能借此切换账号。
 */
@RestController
@RequestMapping("/api/im")
@RequiredArgsConstructor
public class ImController {

    private final ImService imService;
    private final ImRealtimeService realtimeService;
    private final ChatAccountService chatAccountService;

    @GetMapping("/demo/users")
    public ApiResult<List<DemoUser>> demoUsers() {
        return ApiResult.success(imService.listDemoUsers());
    }

    @GetMapping("/conversations")
    public ApiResult<List<ConversationSummary>> conversations(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long studentId) {
        return ApiResult.success(imService.listConversations(currentStudentId(jwt, studentId)));
    }

    @PostMapping("/conversations/direct")
    @OperationLog(module = "实时消息", action = "创建私聊会话")
    public ApiResult<ConversationSummary> createDirect(
            @Valid @RequestBody CreateDirectRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long me = currentStudentId(jwt, request.studentId());
        return ApiResult.success(imService.createDirect(me, request.peerId()));
    }

    @PostMapping("/conversations/group")
    @OperationLog(module = "实时消息", action = "创建群聊会话")
    public ApiResult<ConversationSummary> createGroup(
            @Valid @RequestBody CreateGroupRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long me = currentStudentId(jwt, request.studentId());
        return ApiResult.success(imService.createGroup(me, request.title(), request.memberIds()));
    }

    @GetMapping("/conversations/{id}/messages")
    public ApiResult<MessagePage> messages(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long studentId,
            // afterSeq=0 表示首屏加载最近消息；>0 表示断线重连后的增量补拉。
            @RequestParam(defaultValue = "0") long afterSeq,
            @RequestParam(defaultValue = "50") int limit) {
        return ApiResult.success(imService.getMessages(
                id, currentStudentId(jwt, studentId), afterSeq, limit));
    }

    /**
     * REST 发送通道：WebSocket 不可用时的降级方案。
     * originSessionId 传 null，表示发送方也通过广播接收 message.new。
     */
    @PostMapping("/conversations/{id}/messages")
    @OperationLog(module = "实时消息", action = "发送消息")
    public ApiResult<MessageDto> send(
            @PathVariable Long id,
            @Valid @RequestBody SendMessageRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long senderId = currentStudentId(jwt, request.studentId());
        return ApiResult.success(realtimeService.sendAndBroadcast(
                id, senderId, request.clientMsgId(), request.content(), null));
    }

    @PostMapping("/conversations/{id}/read")
    public ApiResult<Map<String, Object>> read(
            @PathVariable Long id,
            @Valid @RequestBody MarkReadRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        long userId = currentStudentId(jwt, request.studentId());
        long unread = imService.markRead(id, userId, request.seq());
        realtimeService.broadcastRead(id, userId, request.seq(), unread, null);
        return ApiResult.success(Map.of("unreadCount", unread));
    }

    @GetMapping("/conversations/{id}/members")
    public ApiResult<List<MemberSummary>> members(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long studentId) {
        return ApiResult.success(imService.getMembers(id, currentStudentId(jwt, studentId)));
    }

    /**
     * 以登录账号绑定的聊天身份为准；客户端传入其他 studentId 时直接拒绝，
     * 避免“登录一个账号、却用另一个账号的聊天身份发言”。
     */
    private long currentStudentId(Jwt jwt, Long claimedStudentId) {
        if (jwt == null) {
            throw new BizException(AuthCodes.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        long current = chatAccountService.requireStudentId(JwtClaims.userId(jwt));
        if (claimedStudentId != null && claimedStudentId != current) {
            throw new BizException(AuthCodes.FORBIDDEN,
                    "当前登录账号只能使用自己的聊天身份，切换账号请先退出登录");
        }
        return current;
    }
}
