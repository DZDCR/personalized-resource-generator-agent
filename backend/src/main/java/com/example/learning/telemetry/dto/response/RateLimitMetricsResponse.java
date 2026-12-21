package com.example.learning.telemetry.dto.response;

/**
 * 限流与令牌桶指标（供大屏展示）。
 */
public record RateLimitMetricsResponse(
        long timestamp,
        GatewayConfig gateway,
        BucketState bucket,
        Stats stats
) {

    /**
     * 网关限流参数。
     *
     * @param replenishRate   每秒补充令牌数（稳态 QPS）
     * @param burstCapacity   桶容量（瞬时突发上限）
     * @param requestedTokens 单次请求消耗令牌数
     */
    public record GatewayConfig(
            int replenishRate,
            int burstCapacity,
            int requestedTokens,
            String algorithm,
            String keyResolver
    ) {
    }

    /**
     * Redis 中令牌桶的实时状态。
     *
     * @param key        实际使用的限流 key（维度 + 用户/IP）
     * @param tokens     当前令牌数（已按流逝时间补充）
     * @param capacity   桶容量
     * @param ttlSeconds key 剩余存活时间
     * @param active     是否已经创建过桶
     */
    public record BucketState(
            String key,
            double tokens,
            int capacity,
            double replenishRate,
            int requestedTokens,
            long ttlSeconds,
            boolean active
    ) {
    }

    /** 放行 / 被限流的累计次数。 */
    public record Stats(long allowed, long denied) {
    }
}
