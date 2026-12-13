package com.example.learning.logging.web;

import com.example.learning.auth.dto.AuthViews.AuditView;
import com.example.learning.auth.dto.AuthViews.PageView;
import com.example.learning.auth.security.JwtClaims;
import com.example.learning.auth.service.AuthAuditService;
import com.example.learning.common.ApiResult;
import com.example.learning.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * 日志中心：把「系统日志 / 登录日志 / 操作日志」收敛到一个入口。
 *
 * <p>系统日志仍由 {@link LogController} 提供（内存缓冲 + SSE 实时流）；
 * 这里补的是另外两类的数据源——认证审计表 {@code auth_audit_log}。
 * 两类的区分口径见 {@link AuthAuditService#categoryOf(String)}：
 * 登录日志只含认证与会话事件（LOGIN* / LOGOUT / TOKEN_REFRESH），
 * 其余用户、角色、权限、约束、口令变更都算操作日志。
 */
@RestController
@RequestMapping("/api/logs/center")
@RequiredArgsConstructor
public class LogCenterController {

    private final AuthAuditService auditService;

    @GetMapping("/audit")
    public ApiResult<PageView<AuditView>> audit(
            @RequestParam(defaultValue = "LOGIN") String category,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) Boolean success,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) {
            throw new BizException(401, "请先登录后再查看日志");
        }
        boolean login = !AuthAuditService.OPERATION_CATEGORY.equalsIgnoreCase(category);
        String normalized = login ? AuthAuditService.LOGIN_CATEGORY : AuthAuditService.OPERATION_CATEGORY;
        boolean canAudit = JwtClaims.permissions(jwt).contains("rbac:audit:read");

        if (!canAudit) {
            // 普通用户只能看自己的登录记录；操作日志属于管理审计，不对外开放
            if (!login) {
                throw new BizException(403, "只有管理员或审计员可以查看操作日志");
            }
            return ApiResult.success(auditService.search(normalized, eventType, JwtClaims.username(jwt),
                    success, from, to, page, size, JwtClaims.userId(jwt)));
        }
        return ApiResult.success(auditService.search(normalized, eventType, username,
                success, from, to, page, size, null));
    }

    /** 分类下的事件类型，前端用来渲染筛选下拉。 */
    @GetMapping("/audit/event-types")
    public ApiResult<List<String>> eventTypes(@RequestParam(defaultValue = "LOGIN") String category) {
        return ApiResult.success(auditService.eventTypes(category));
    }
}
