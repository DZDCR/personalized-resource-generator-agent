package com.example.learning.telemetry.service;

import com.example.learning.config.GatewayRateLimitProperties;
import com.example.learning.config.RateLimitProperties;
import com.example.learning.telemetry.dto.response.RateLimitMetricsResponse;
import com.example.learning.telemetry.dto.response.RateLimitMetricsResponse.BucketState;
import com.example.learning.telemetry.dto.response.RateLimitMetricsResponse.GatewayConfig;
import com.example.learning.telemetry.dto.response.RateLimitMetricsResponse.Stats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 读取限流与令牌桶指标。
 *
 * <p>令牌桶存在 Redis Hash：tokens（令牌数）、ts（上次刷新时间）。
 * 展示时按流逝时间补算当前令牌数，但不会写回 Redis，避免监控本身影响限流状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RateLimitMetricsService {

    private static final String BUCKET_PATTERN = "rl:api:*";
    private static final String DEFAULT_KEY = "rl:api:ip:127.0.0.1";
    private static final String ALLOWED_KEY = "rl:stat:allowed";
    private static final String DENIED_KEY = "rl:stat:denied";

    private final StringRedisTemplate stringRedisTemplate;
    private final RateLimitProperties rateLimitProperties;
    private final GatewayRateLimitProperties gatewayRateLimitProperties;

    public RateLimitMetricsResponse metrics() {
        String key = latestBucketKey();
        Map<Object, Object> values = stringRedisTemplate.opsForHash().entries(key);
        boolean active = !values.isEmpty();

        double tokens;
        long timestamp = toLong(values.get("ts"));
        if (active) {
            double stored = toDouble(values.get("tokens"));
            double elapsedSeconds = Math.max(0, System.currentTimeMillis() - timestamp) / 1000.0;
            tokens = Math.min(rateLimitProperties.getBurstCapacity(),
                    stored + elapsedSeconds * rateLimitProperties.getReplenishRate());
        } else {
            tokens = rateLimitProperties.getBurstCapacity();
        }

        Long ttl = stringRedisTemplate.getExpire(key);

        GatewayConfig gateway = new GatewayConfig(
                gatewayRateLimitProperties.getReplenishRate(),
                gatewayRateLimitProperties.getBurstCapacity(),
                gatewayRateLimitProperties.getRequestedTokens(),
                "Redis 令牌桶（Lua 原子执行）",
                "X-User-Id 优先，缺省按客户端 IP");

        BucketState bucket = new BucketState(
                key,
                Math.round(tokens * 10) / 10.0,
                rateLimitProperties.getBurstCapacity(),
                rateLimitProperties.getReplenishRate(),
                rateLimitProperties.getRequestedTokens(),
                ttl == null ? -2 : ttl,
                active);

        Stats stats = new Stats(readCounter(ALLOWED_KEY), readCounter(DENIED_KEY));
        return new RateLimitMetricsResponse(System.currentTimeMillis(), gateway, bucket, stats);
    }

    /** 取最近活跃的令牌桶（用户维度或 IP 维度）。 */
    private String latestBucketKey() {
        String latestKey = DEFAULT_KEY;
        long latestTimestamp = -1;
        try (Cursor<String> cursor = stringRedisTemplate.scan(
                ScanOptions.scanOptions().match(BUCKET_PATTERN).count(100).build())) {
            while (cursor.hasNext()) {
                String candidate = cursor.next();
                long timestamp = toLong(stringRedisTemplate.opsForHash().get(candidate, "ts"));
                if (timestamp > latestTimestamp) {
                    latestTimestamp = timestamp;
                    latestKey = candidate;
                }
            }
        } catch (Exception e) {
            log.debug("scan rate limit buckets failed: {}", e.getMessage());
        }
        return latestKey;
    }

    private long readCounter(String key) {
        String value = stringRedisTemplate.opsForValue().get(key);
        return value == null ? 0L : toLong(value);
    }

    private long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private double toDouble(Object value) {
        if (value == null) {
            return 0;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
