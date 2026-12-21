package com.example.learning.telemetry.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 基于 Redis + Lua 的令牌桶限流器。
 *
 * <p>存储结构：Hash，字段 tokens（当前令牌数）、ts（上次刷新时间戳）。
 * 整个"读-算-写"由 Lua 在 Redis 内原子完成，多实例部署时无需加锁。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisRateLimiter {

    /** 桶空闲多久后自动删除，避免无用 key 堆积 */
    private static final long BUCKET_TTL_SECONDS = 120;

    private final StringRedisTemplate stringRedisTemplate;
    @SuppressWarnings("rawtypes")
    private final DefaultRedisScript<List> tokenBucketScript;

    /**
     * 尝试获取令牌。
     *
     * @param key            限流维度 key（如 rl:api:user:1）
     * @param capacity       桶容量
     * @param replenishRate  每秒补充令牌数
     * @param requestedTokens 本次消耗令牌数
     */
    public RateLimitResult tryAcquire(String key, int capacity, double replenishRate, int requestedTokens) {
        List<?> result;
        try {
            result = stringRedisTemplate.execute(
                    tokenBucketScript,
                    List.of(key),
                    String.valueOf(capacity),
                    String.valueOf(replenishRate),
                    String.valueOf(requestedTokens),
                    String.valueOf(System.currentTimeMillis()),
                    String.valueOf(BUCKET_TTL_SECONDS));
        } catch (RuntimeException ex) {
            // Redis 不可用（未启动、需要密码、网络不通）时放行：
            // 限流是保护手段，不应成为所有接口 500 的单点故障。
            log.warn("rate limiter unavailable, request allowed: {}", ex.getMessage());
            return new RateLimitResult(true, capacity, 0);
        }

        if (result == null || result.size() < 3) {
            // 脚本异常时不阻断业务，记录日志即可（限流是保护手段，不是业务前置条件）
            log.warn("token bucket script returned unexpected result: {}", result);
            return new RateLimitResult(true, capacity, 0);
        }

        long allowed = ((Number) result.get(0)).longValue();
        long remaining = ((Number) result.get(1)).longValue();
        long retryAfterMs = ((Number) result.get(2)).longValue();
        return new RateLimitResult(allowed == 1, remaining, retryAfterMs);
    }
}
