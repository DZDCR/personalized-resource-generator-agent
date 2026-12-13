package com.example.learning.logging.web;

import com.example.learning.auth.security.ClientInfo;
import com.example.learning.auth.security.JwtClaims;
import com.example.learning.auth.service.AuthAuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * 业务操作日志拦截器：把「谁做了什么」写进审计表，供日志中心的「操作日志」页签查询。
 *
 * <p>和 {@link RequestLogInterceptor} 的分工：
 * <ul>
 *   <li>请求日志（系统日志）面向排障：方法、路径、状态码、耗时，谁访问的都一样；</li>
 *   <li>操作日志面向追责：只记会改变数据的请求（POST/PUT/PATCH/DELETE），带用户、动作名、结果。</li>
 * </ul>
 *
 * <p>只记录白名单内的业务动作，登录/登出交给登录日志，权限管理的增删改由
 * {@code RbacAdminService} 自己写更精确的事件，这里排除掉避免重复。
 */
@Component
@RequiredArgsConstructor
public class OperationLogInterceptor implements HandlerInterceptor {

    private static final String START_ATTR = OperationLogInterceptor.class.getName() + ".start";

    private final AuthAuditService auditService;
    private final AntPathMatcher matcher = new AntPathMatcher();

    /** 一条映射规则：什么方法 + 什么路径 = 什么业务动作。 */
    private record Rule(String method, String pattern, String eventType, String action) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("POST", "/api/chat", "CHAT_SEND", "发送对话消息"),
            new Rule("POST", "/api/tutor/ask", "TUTOR_ASK", "向 AI 提问"),
            new Rule("POST", "/api/resources/generate", "RESOURCE_GENERATE", "生成学习资源"),
            new Rule("POST", "/api/path/generate", "PATH_GENERATE", "生成学习路径"),
            new Rule("POST", "/api/quiz/submit", "QUIZ_SUBMIT", "提交随堂测验"),
            new Rule("POST", "/api/telemetry/*/*", "TELEMETRY_REPORT", "上报学习行为"),
            new Rule("POST", "/api/im/conversations/direct", "IM_CREATE_DIRECT", "发起私聊"),
            new Rule("POST", "/api/im/conversations/group", "IM_CREATE_GROUP", "创建群聊"),
            new Rule("POST", "/api/im/conversations/*/messages", "IM_SEND", "发送群聊消息"),
            new Rule("POST", "/api/im/conversations/*/read", "IM_READ", "标记会话已读"),
            new Rule("POST", "/api/upload/token", "UPLOAD_TOKEN", "申请上传凭证"),
            new Rule("POST", "/api/upload/batch", "UPLOAD_BATCH", "批量登记上传文件"),
            new Rule("DELETE", "/api/upload/files/*", "UPLOAD_DELETE", "删除上传文件"),
            new Rule("POST", "/api/ops/prompts/reload", "PROMPT_RELOAD", "重载提示词")
    );

    /** 这些前缀不归操作日志管：登录、权限管理自带审计，日志中心自身是技术设施。 */
    private static final List<String> EXCLUDED_PREFIXES = List.of(
            "/api/auth/", "/api/admin/", "/api/logs/", "/api/upload/hooks"
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (shouldRecord(request)) {
            request.setAttribute(START_ATTR, System.currentTimeMillis());
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        Object start = request.getAttribute(START_ATTR);
        if (start == null) {
            return;
        }
        String path = request.getRequestURI();
        String method = request.getMethod();
        Rule rule = match(method, path);
        if (rule == null) {
            // 没配规则的写接口用通用事件兜底，保证「改了数据就有记录」
            rule = new Rule(method, path, "API_OPERATION", "业务操作");
        }

        int status = response.getStatus();
        boolean success = status < 400 && ex == null;
        long cost = System.currentTimeMillis() - (Long) start;
        String detail = String.format("%s（%s %s，HTTP %d，%dms）",
                rule.action(), method, path, status, cost);

        String username = "匿名访客";
        Long userId = null;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            username = JwtClaims.username(jwt);
            try {
                userId = JwtClaims.userId(jwt);
            } catch (RuntimeException ignored) {
                // 令牌里没有 uid 时只记用户名，不影响业务
            }
        }

        auditService.record(rule.eventType(), username, userId, success,
                ClientInfo.of(request), detail);
    }

    private boolean shouldRecord(HttpServletRequest request) {
        String method = request.getMethod();
        if (!"POST".equals(method) && !"PUT".equals(method)
                && !"PATCH".equals(method) && !"DELETE".equals(method)) {
            return false;
        }
        String path = request.getRequestURI();
        if (!path.startsWith("/api/")) {
            return false;
        }
        return EXCLUDED_PREFIXES.stream().noneMatch(path::startsWith);
    }

    private Rule match(String method, String path) {
        for (Rule rule : RULES) {
            if (rule.method().equals(method) && matcher.match(rule.pattern(), path)) {
                return rule;
            }
        }
        return null;
    }
}
