package com.example.learning.config;

import com.example.learning.telemetry.service.RateLimitResult;
import com.example.learning.telemetry.service.RedisRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 后端第二道限流（网关之后）。
 *
 * <p>网关挡住入口流量，这里再按"用户维度"做一次保护：
 * 即使请求绕过了网关（内网直连 8080），仍然会受限。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiRateLimitInterceptor implements HandlerInterceptor {

    private final RedisRateLimiter rateLimiter;
    private final RateLimitProperties properties;
    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String userId = request.getHeader("X-User-Id");
        String dimension = StringUtils.hasText(userId) ? "user:" + userId : "ip:" + request.getRemoteAddr();

        RateLimitResult result = rateLimiter.tryAcquire(
                "rl:api:" + dimension,
                properties.getBurstCapacity(),
                properties.getReplenishRate(),
                properties.getRequestedTokens());

        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.remaining()));

        // 累计放行/限流次数，供监控大屏展示；统计失败不能影响业务请求
        try {
            stringRedisTemplate.opsForValue()
                    .increment(result.allowed() ? "rl:stat:allowed" : "rl:stat:denied");
        } catch (RuntimeException ex) {
            log.debug("rate limit stats unavailable: {}", ex.getMessage());
        }

        if (result.allowed()) {
            return true;
        }

        log.debug("rate limited: dimension={}, retryAfterMs={}", dimension, result.retryAfterMs());
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(Math.max(1, result.retryAfterMs() / 1000)));
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":429,\"message\":\"请求过于频繁，请稍后重试\",\"data\":null}");
        return false;
    }
}
