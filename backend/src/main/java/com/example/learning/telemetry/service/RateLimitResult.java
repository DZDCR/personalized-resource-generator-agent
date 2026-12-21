package com.example.learning.telemetry.service;

/**
 * 限流判定结果。
 *
 * @param allowed      是否放行
 * @param remaining    剩余令牌数
 * @param retryAfterMs 建议多久后重试（毫秒）
 */
public record RateLimitResult(boolean allowed, long remaining, long retryAfterMs) {
}
